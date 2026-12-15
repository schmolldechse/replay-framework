package dev.voldechse.replayframework.api.recording;

import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import net.kyori.adventure.key.Key;

/**
 * Immutable per-recording packet capture policy.
 *
 * <p>Connection-control and unsupported packets intentionally do not have a
 * public category here. The adapter must reject them independently of this
 * policy.</p>
 */
public final class CapturePolicy {

    /** Public semantic categories that a recording may exclude. */
    public enum PacketCategory {
        /** Long-lived client-visible state. */
        STATEFUL,
        /** Short-lived effects such as sounds or particles. */
        EPHEMERAL,
        /** User-configurable presentation packets such as chat or titles. */
        CONFIGURABLE
    }

    /** How private per-recipient effects are captured. */
    public enum PrivateEffectRoute {
        /** Never record a private effect copy. */
        DROP,
        /** Keep a private effect copy in the recipient's state track. */
        STATE,
        /** Explicitly promote a private effect copy into the scene. */
        SCENE
    }

    /** How private chat messages are captured. Never promoted to the scene. */
    public enum PrivateChatRoute {
        /** Never record a private chat copy. */
        DROP,
        /** Keep a private chat copy in the recipient's state track. */
        STATE
    }

    private static final Predicate<ChatContext> DEFAULT_CHAT_VISIBILITY =
            CapturePolicy::isPublicChat;

    private final boolean includeChat;
    private final Predicate<String> chatFilter;
    private final Predicate<ChatContext> chatVisibility;
    private final Set<Key> allowedCustomPayloadKeys;
    private final Set<PacketCategory> excludedPacketCategories;
    private final PrivateEffectRoute privateEffects;
    private final PrivateChatRoute privateChat;
    private final boolean includePublicAnnouncements;

    private CapturePolicy(Builder builder) {
        this.includeChat = builder.includeChat;
        this.chatFilter = builder.chatFilter;
        this.chatVisibility = builder.chatVisibility;
        this.allowedCustomPayloadKeys = Set.copyOf(builder.allowedCustomPayloadKeys);
        this.excludedPacketCategories = Set.copyOf(builder.excludedPacketCategories);
        this.privateEffects = builder.privateEffects;
        this.privateChat = builder.privateChat;
        this.includePublicAnnouncements = builder.includePublicAnnouncements;
    }

    /**
     * Creates a builder with chat enabled, an allow-all chat filter, the
     * default chat visibility rule, private effects and private chat in the
     * recipient state and public titles disabled.
     *
     * @return a new capture-policy builder
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * The default chat visibility rule: explicit private vanilla types and
     * one-player overlays are never public; public vanilla broadcasts and
     * messages delivered to every online player are public.
     *
     * @return the default chat visibility predicate
     */
    public static Predicate<ChatContext> defaultChatVisibility() {
        return DEFAULT_CHAT_VISIBILITY;
    }

    private static boolean isPublicChat(ChatContext context) {
        if (context.vanillaPrivateType()) {
            return false;
        }
        return context.intrinsicVanillaBroadcast() || context.allOnlineRecipients();
    }

    /** Returns whether chat packets are eligible for capture. */
    public boolean includeChat() {
        return includeChat;
    }

    /** Returns the filter applied to normalized chat text when chat is enabled. */
    public Predicate<String> chatFilter() {
        return chatFilter;
    }

    /** Returns the visibility predicate applied to each chat message. */
    public Predicate<ChatContext> chatVisibility() {
        return chatVisibility;
    }

    /** Returns the exact custom-payload channels allowed by this policy. */
    public Set<Key> allowedCustomPayloadKeys() {
        return allowedCustomPayloadKeys;
    }

    /** Returns the semantic packet categories excluded by this policy. */
    public Set<PacketCategory> excludedPacketCategories() {
        return excludedPacketCategories;
    }

    /** Returns how private per-recipient effects are captured. */
    public PrivateEffectRoute privateEffects() {
        return privateEffects;
    }

    /** Returns how private chat messages are captured. */
    public PrivateChatRoute privateChat() {
        return privateChat;
    }

    /** Returns whether public titles and action bars may be captured. */
    public boolean includePublicAnnouncements() {
        return includePublicAnnouncements;
    }

    /** Builder for an immutable {@link CapturePolicy}. */
    public static final class Builder {
        private boolean includeChat = true;
        private Predicate<String> chatFilter = message -> true;
        private Predicate<ChatContext> chatVisibility = DEFAULT_CHAT_VISIBILITY;
        private final Set<Key> allowedCustomPayloadKeys = new LinkedHashSet<>();
        private final Set<PacketCategory> excludedPacketCategories = new LinkedHashSet<>();
        private PrivateEffectRoute privateEffects = PrivateEffectRoute.STATE;
        private PrivateChatRoute privateChat = PrivateChatRoute.STATE;
        private boolean includePublicAnnouncements;

        private Builder() {
        }

        /** Enables or disables chat eligibility. */
        public Builder includeChat(boolean includeChat) {
            this.includeChat = includeChat;
            return this;
        }

        /** Sets the predicate applied to normalized chat text. */
        public Builder chatFilter(Predicate<String> chatFilter) {
            this.chatFilter = Objects.requireNonNull(chatFilter, "chatFilter");
            return this;
        }

        /**
         * Sets the predicate deciding whether a chat message is public scene
         * content. Returning {@code false} routes the message through the
         * private-chat route.
         */
        public Builder chatVisibility(Predicate<ChatContext> chatVisibility) {
            this.chatVisibility = Objects.requireNonNull(chatVisibility, "chatVisibility");
            return this;
        }

        /** Adds an exact custom-payload channel to the allowlist. */
        public Builder allowCustomPayload(Key channel) {
            allowedCustomPayloadKeys.add(Objects.requireNonNull(channel, "channel"));
            return this;
        }

        /** Excludes a semantic packet category. */
        public Builder excludePacketCategory(PacketCategory category) {
            excludedPacketCategories.add(Objects.requireNonNull(category, "category"));
            return this;
        }

        /** Sets the route for private per-recipient effects. */
        public Builder privateEffects(PrivateEffectRoute route) {
            this.privateEffects = Objects.requireNonNull(route, "route");
            return this;
        }

        /** Sets the route for private chat messages. */
        public Builder privateChat(PrivateChatRoute route) {
            this.privateChat = Objects.requireNonNull(route, "route");
            return this;
        }

        /**
         * Enables capture of public titles and action bars delivered to every
         * online player. Disabled by default.
         */
        public Builder includePublicAnnouncements(boolean includePublicAnnouncements) {
            this.includePublicAnnouncements = includePublicAnnouncements;
            return this;
        }

        /** Builds an immutable policy snapshot. */
        public CapturePolicy build() {
            return new CapturePolicy(this);
        }
    }
}
