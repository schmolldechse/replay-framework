package dev.voldechse.replayframework.adapter.paper.capture;

import dev.voldechse.replayframework.adapter.CaptureAnchor;
import dev.voldechse.replayframework.adapter.CaptureChat;
import dev.voldechse.replayframework.adapter.CaptureContext;
import dev.voldechse.replayframework.adapter.CaptureDelivery;
import dev.voldechse.replayframework.adapter.CaptureSubject;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.CaptureAudience;
import dev.voldechse.replayframework.api.recording.ChatContext;
import dev.voldechse.replayframework.format.track.TrackSubject;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;
import net.kyori.adventure.key.Key;

/**
 * Collects player-connection copies of one event over a server-tick window and
 * decides its delivery according to the definition's declared audience and the
 * server-sends authority evidence.
 *
 * <p>The aggregator is shared by all recordings. It never filters by a
 * recording's scope: delivery facts are attached to every emitted packet and
 * each recording applies its own scope and policy in the core.</p>
 */
final class DeliveryAggregator {

    /** Deferred events stay open for the tick they first appeared in and the next one. */
    private static final long OPEN_TICKS = 1L;
    /**
     * How long a hook confirmation stays authoritative for player copies that
     * are still queued on a connection's event loop. The hook runs on the
     * server thread; the connection tap sees the same packet several ticks
     * later while a connection is busy encoding a burst of chunks.
     */
    private static final long AUTHORITY_TICKS = 5L;

    private final Supplier<Set<UUID>> onlinePlayers;
    private final Function<UUID, Optional<CaptureAnchor>> anchors;
    private final Map<GroupKey, OpenGroup> open = new HashMap<>();
    private final Map<GroupKey, Long> recentMultiRecipient = new HashMap<>();
    private final Map<GroupKey, Long> recentAuthority = new HashMap<>();
    private long lastSweptTick = -1L;

    DeliveryAggregator(
            Supplier<Set<UUID>> onlinePlayers,
            Function<UUID, Optional<CaptureAnchor>> anchors) {
        this.onlinePlayers = Objects.requireNonNull(onlinePlayers, "onlinePlayers");
        this.anchors = Objects.requireNonNull(anchors, "anchors");
    }

    synchronized List<PreparedPacket> capturePlayerCopy(
            int packetId,
            byte[] payload,
            CaptureContext context,
            UUID recipientId,
            String recipientName,
            CaptureAudience audience,
            Optional<Object> identity,
            long serverTick) {
        Objects.requireNonNull(payload, "payload");
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(recipientId, "recipientId");
        Objects.requireNonNull(recipientName, "recipientName");
        Objects.requireNonNull(audience, "audience");
        Objects.requireNonNull(identity, "identity");
        sweep(serverTick);

        List<PreparedPacket> result = resolveExpiredLocked(serverTick);
        CaptureSubject subject = new CaptureSubject(
                TrackSubject.player(recipientId), recipientName);
        PendingCopy pending = new PendingCopy(
                recipientId, recipientName, packetId, payload, context);
        Key world = context.worldWide() ? null : context.world().orElse(null);
        Optional<GroupKey> key = identity.map(value -> new GroupKey(packetId, world, value));

        switch (audience) {
            case SHARED_STATE -> result.add(PreparedPacket.of(
                    packetId, payload, context.withDelivery(
                            CaptureDelivery.sharedState(subject, identity))));
            case RECIPIENT_EFFECT -> result.add(privateCopy(pending, identity));
            case SERVER_AUTHORITY -> {
                if (key.isEmpty()) {
                    result.add(privateCopy(pending, identity));
                } else if (isRecentAuthority(key.get(), serverTick)) {
                    return result;
                } else {
                    OpenGroup group = open.computeIfAbsent(
                            key.get(), ignored -> new OpenGroup(key.get(), audience, serverTick));
                    group.add(pending);
                }
            }
            case EAR_WORLD_INHERENT -> result.add(PreparedPacket.of(
                    packetId, payload, context.withDelivery(
                            CaptureDelivery.publicScene(subject, identity))));
            case EAR_WORLD_MULTI_RECIPIENT -> {
                if (key.isEmpty()) {
                    result.add(privateCopy(pending, identity));
                } else if (!isRecentMultiRecipient(key.get(), serverTick)) {
                    OpenGroup group = open.computeIfAbsent(
                            key.get(), ignored -> new OpenGroup(key.get(), audience, serverTick));
                    group.add(pending);
                }
            }
            case CHAT -> {
                if (key.isEmpty()) {
                    Set<UUID> online = onlinePlayers.get();
                    Set<UUID> recipients = Set.of(recipientId);
                    result.add(chatCopy(pending, new Object(), recipients, online));
                } else {
                    OpenGroup group = open.computeIfAbsent(
                            key.get(), ignored -> new OpenGroup(key.get(), audience, serverTick));
                    group.add(pending);
                }
            }
            case ANNOUNCEMENT -> {
                if (key.isEmpty()) {
                    Set<UUID> online = onlinePlayers.get();
                    Set<UUID> recipients = Set.of(recipientId);
                    result.add(announcementCopy(
                            pending, new Object(), recipients, online));
                } else {
                    OpenGroup group = open.computeIfAbsent(
                            key.get(), ignored -> new OpenGroup(key.get(), audience, serverTick));
                    group.add(pending);
                }
            }
            case DELIVERED_BY_SCENE -> {
                // The scene supplies the packet; player observations are dropped.
            }
        }
        return result;
    }

    synchronized List<PreparedPacket> captureAuthority(
            int packetId,
            byte[] payload,
            CaptureContext context,
            CaptureAudience audience,
            Optional<Object> identity,
            long serverTick) {
        Objects.requireNonNull(payload, "payload");
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(audience, "audience");
        Objects.requireNonNull(identity, "identity");
        sweep(serverTick);
        List<PreparedPacket> result = resolveExpiredLocked(serverTick);
        if (audience != CaptureAudience.SERVER_AUTHORITY) {
            return result;
        }
        Key world = context.worldWide() ? null : context.world().orElse(null);
        if (identity.isPresent()) {
            GroupKey key = new GroupKey(packetId, world, identity.get());
            open.remove(key);
            recentAuthority.put(key, serverTick);
        }
        CaptureDelivery delivery = identity
                .map(CaptureDelivery::publicScene)
                .orElseGet(CaptureDelivery::publicScene);
        result.add(PreparedPacket.of(
                packetId, payload, context.withDelivery(delivery)));
        return result;
    }

    /** Closes every open event whose receive window has ended. */
    synchronized List<PreparedPacket> flush(long serverTick) {
        sweep(serverTick);
        return resolveExpiredLocked(serverTick);
    }

    /**
     * Resolves every pending event immediately, regardless of its window.
     * Used before a checkpoint barrier so pending events never move past it.
     */
    synchronized List<PreparedPacket> flushAll(long serverTick) {
        sweep(serverTick);
        List<PreparedPacket> result = new ArrayList<>();
        Iterator<Map.Entry<GroupKey, OpenGroup>> iterator = open.entrySet().iterator();
        while (iterator.hasNext()) {
            OpenGroup group = iterator.next().getValue();
            iterator.remove();
            result.addAll(resolveGroup(group, serverTick));
        }
        return result;
    }

    /** Drops all pending events; used when capture shuts down. */
    synchronized void clear() {
        open.clear();
        recentMultiRecipient.clear();
        recentAuthority.clear();
        lastSweptTick = -1L;
    }

    synchronized int openEvents() {
        return open.size();
    }

    private List<PreparedPacket> resolveExpiredLocked(long serverTick) {
        List<PreparedPacket> result = new ArrayList<>();
        Iterator<Map.Entry<GroupKey, OpenGroup>> iterator = open.entrySet().iterator();
        while (iterator.hasNext()) {
            OpenGroup group = iterator.next().getValue();
            if (!group.expiredAt(serverTick)) {
                continue;
            }
            iterator.remove();
            result.addAll(resolveGroup(group, serverTick));
        }
        return result;
    }

    private List<PreparedPacket> resolveGroup(OpenGroup group, long serverTick) {
        List<PreparedPacket> result = new ArrayList<>();
        if (group.audience == CaptureAudience.SERVER_AUTHORITY) {
            Optional<Object> identity = Optional.of(group.key.identity);
            for (PendingCopy copy : group.copies) {
                result.add(privateCopy(copy, identity));
            }
            return result;
        }
        if (group.audience == CaptureAudience.EAR_WORLD_MULTI_RECIPIENT) {
            if (group.recipients.size() >= 2) {
                Optional<Object> identity = Optional.of(group.key.identity);
                for (PendingCopy copy : group.copies) {
                    result.add(PreparedPacket.of(
                            copy.packetId, copy.payload, copy.context.withDelivery(
                                    CaptureDelivery.publicScene(copy.subject(), identity))));
                }
                recentMultiRecipient.put(group.key, group.firstTick);
            } else {
                Optional<Object> identity = Optional.of(group.key.identity);
                for (PendingCopy copy : group.copies) {
                    result.add(privateCopy(copy, identity));
                }
            }
            return result;
        }
        if (group.audience == CaptureAudience.CHAT) {
            Set<UUID> online = onlinePlayers.get();
            for (PendingCopy copy : group.copies) {
                result.add(chatCopy(copy, group.key.identity, group.recipients, online));
            }
            return result;
        }
        if (group.audience == CaptureAudience.ANNOUNCEMENT) {
            Set<UUID> online = onlinePlayers.get();
            for (PendingCopy copy : group.copies) {
                result.add(announcementCopy(copy, group.key.identity, group.recipients, online));
            }
            return result;
        }
        throw new IllegalStateException("unsupported open delivery audience: " + group.audience);
    }

    private PreparedPacket privateCopy(PendingCopy copy, Optional<Object> identity) {
        Optional<CaptureAnchor> anchor = anchors.apply(copy.recipientId);
        CaptureDelivery delivery = CaptureDelivery.privateRecipient(
                copy.subject(), identity, anchor);
        return PreparedPacket.of(
                copy.packetId, copy.payload, copy.context.withDelivery(delivery));
    }

    private PreparedPacket chatCopy(
            PendingCopy copy,
            Object identity,
            Set<UUID> recipients,
            Set<UUID> online) {
        CaptureChat metadata = copy.context.chat().orElseThrow(
                () -> new IllegalStateException("chat delivery needs chat metadata"));
        String text = copy.context.normalizedChat().orElse("");
        boolean allOnline = allOnline(recipients, online);
        ChatContext chat = new ChatContext(
                metadata.senderId(),
                metadata.senderName(),
                metadata.kind(),
                text,
                metadata.chatTypeKey(),
                recipients,
                online.size(),
                allOnline,
                metadata.vanillaPrivateType(),
                metadata.intrinsicPublic());
        CaptureDelivery delivery = CaptureDelivery.chat(
                copy.subject(), identity, chat, anchors.apply(copy.recipientId));
        return PreparedPacket.of(
                copy.packetId, copy.payload, copy.context.withDelivery(delivery));
    }

    private PreparedPacket announcementCopy(
            PendingCopy copy,
            Object identity,
            Set<UUID> recipients,
            Set<UUID> online) {
        CaptureDelivery delivery = CaptureDelivery.announcement(
                copy.subject(),
                identity,
                recipients,
                online.size(),
                allOnline(recipients, online),
                false);
        return PreparedPacket.of(
                copy.packetId, copy.payload, copy.context.withDelivery(delivery));
    }

    private static boolean allOnline(Set<UUID> recipients, Set<UUID> online) {
        return !online.isEmpty() && recipients.containsAll(online);
    }

    private boolean isRecentMultiRecipient(GroupKey key, long tick) {
        return isRecent(recentMultiRecipient, key, tick, OPEN_TICKS);
    }

    private boolean isRecentAuthority(GroupKey key, long tick) {
        return isRecent(recentAuthority, key, tick, AUTHORITY_TICKS);
    }

    private static boolean isRecent(
            Map<GroupKey, Long> recent, GroupKey key, long tick, long ticks) {
        Long anchor = recent.get(key);
        if (anchor == null) {
            return false;
        }
        if (tick > anchor + ticks) {
            recent.remove(key);
            return false;
        }
        return true;
    }

    private void sweep(long tick) {
        if (tick <= lastSweptTick) {
            return;
        }
        lastSweptTick = tick;
        recentMultiRecipient.entrySet()
                .removeIf(entry -> tick > entry.getValue() + OPEN_TICKS);
        recentAuthority.entrySet()
                .removeIf(entry -> tick > entry.getValue() + AUTHORITY_TICKS);
    }

    record PreparedPacket(int packetId, byte[] payload, CaptureContext context) {
        PreparedPacket {
            Objects.requireNonNull(payload, "payload");
            Objects.requireNonNull(context, "context");
            payload = payload.clone();
        }

        static PreparedPacket of(int packetId, byte[] payload, CaptureContext context) {
            return new PreparedPacket(packetId, payload, context);
        }

        @Override
        public byte[] payload() {
            return payload.clone();
        }
    }

    private record PendingCopy(
            UUID recipientId,
            String recipientName,
            int packetId,
            byte[] payload,
            CaptureContext context) {
        PendingCopy {
            payload = payload.clone();
        }

        @Override
        public byte[] payload() {
            return payload.clone();
        }

        CaptureSubject subject() {
            return new CaptureSubject(TrackSubject.player(recipientId), recipientName);
        }
    }

    private record GroupKey(int packetId, Key world, Object identity) {
    }

    private static final class OpenGroup {
        private final GroupKey key;
        private final CaptureAudience audience;
        private final long firstTick;
        private final Set<UUID> recipients = new LinkedHashSet<>();
        private final List<PendingCopy> copies = new ArrayList<>();

        private OpenGroup(GroupKey key, CaptureAudience audience, long firstTick) {
            this.key = key;
            this.audience = audience;
            this.firstTick = firstTick;
        }

        private void add(PendingCopy copy) {
            copies.add(copy);
            recipients.add(copy.recipientId);
        }

        private boolean expiredAt(long tick) {
            return tick > firstTick + OPEN_TICKS;
        }
    }
}
