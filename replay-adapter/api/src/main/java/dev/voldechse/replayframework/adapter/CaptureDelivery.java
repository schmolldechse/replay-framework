package dev.voldechse.replayframework.adapter;

import dev.voldechse.replayframework.api.recording.ChatContext;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Delivery facts of one captured packet after the adapter has observed its
 * audience. The core applies the recording's scope and capture policy to
 * these facts; it never reconstructs publicity from delivery counts again.
 *
 * @param kind the semantic delivery route
 * @param recipient the recipient subject for private, chat, announcement or
 *                  shared-state copies
 * @param identity the event identity shared by copies of one delivery event
 * @param chat the complete chat facts, when {@code kind == CHAT}
 * @param anchor the recipient's latest world position, when known
 * @param onlinePlayers online players at the sending tick, when known
 * @param recipients recipient connections observed for the event
 * @param allOnlineRecipients whether every online player received the event
 * @param intrinsicPublic whether the event is intrinsically public
 */
public record CaptureDelivery(
        Kind kind,
        Optional<CaptureSubject> recipient,
        Optional<Object> identity,
        Optional<ChatContext> chat,
        Optional<CaptureAnchor> anchor,
        int onlinePlayers,
        Set<UUID> recipients,
        boolean allOnlineRecipients,
        boolean intrinsicPublic) {

    /** The semantic route of a captured packet. */
    public enum Kind {
        /** An authoritative public scene packet, already coalesced. */
        PUBLIC_SCENE,
        /** Recipient-owned protocol state such as health or experience. */
        RECIPIENT_STATE,
        /** Shared world state whose copies merge per recipient. */
        SHARED_STATE,
        /** One recipient's private perspective effect. */
        PRIVATE_RECIPIENT,
        /** One recipient copy of a chat message with complete chat facts. */
        CHAT,
        /** One recipient copy of a public announcement with coverage facts. */
        ANNOUNCEMENT
    }

    /** Validates and freezes the delivery facts. */
    public CaptureDelivery {
        Objects.requireNonNull(kind, "kind");
        recipient = Objects.requireNonNull(recipient, "recipient");
        identity = Objects.requireNonNull(identity, "identity");
        chat = Objects.requireNonNull(chat, "chat");
        anchor = Objects.requireNonNull(anchor, "anchor");
        recipients = Set.copyOf(Objects.requireNonNull(recipients, "recipients"));
        if (onlinePlayers < 0) {
            throw new IllegalArgumentException("onlinePlayers must not be negative");
        }
        if (kind == Kind.CHAT && chat.isEmpty()) {
            throw new IllegalArgumentException("chat delivery needs chat facts");
        }
        if ((kind == Kind.PRIVATE_RECIPIENT || kind == Kind.CHAT
                || kind == Kind.ANNOUNCEMENT) && recipient.isEmpty()) {
            throw new IllegalArgumentException(kind + " delivery needs a recipient");
        }
    }

    /** Delivery facts for one hook-authoritative public scene packet. */
    public static CaptureDelivery publicScene(Object identity) {
        return new CaptureDelivery(
                Kind.PUBLIC_SCENE, Optional.empty(), Optional.of(identity),
                Optional.empty(), Optional.empty(), 0, Set.of(), false, false);
    }

    /** Delivery facts for one inherently public ear copy. */
    public static CaptureDelivery publicScene(
            CaptureSubject recipient, Optional<Object> identity) {
        return new CaptureDelivery(
                Kind.PUBLIC_SCENE, Optional.of(recipient), identity,
                Optional.empty(), Optional.empty(), 0, Set.of(), false, false);
    }

    /** Delivery facts for one public scene event without a shared identity. */
    public static CaptureDelivery publicScene() {
        return new CaptureDelivery(
                Kind.PUBLIC_SCENE, Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), 0, Set.of(), false, false);
    }

    /** Delivery facts for a recipient-owned state packet. */
    public static CaptureDelivery recipientState(CaptureSubject recipient) {
        return new CaptureDelivery(
                Kind.RECIPIENT_STATE, Optional.of(recipient), Optional.empty(),
                Optional.empty(), Optional.empty(), 0, Set.of(), false, false);
    }

    /** Delivery facts for one copy of a shared state event. */
    public static CaptureDelivery sharedState(
            CaptureSubject recipient, Optional<Object> identity) {
        return new CaptureDelivery(
                Kind.SHARED_STATE, Optional.of(recipient), identity,
                Optional.empty(), Optional.empty(), 0, Set.of(), false, false);
    }

    /** Delivery facts for one private perspective effect copy. */
    public static CaptureDelivery privateRecipient(
            CaptureSubject recipient,
            Optional<Object> identity,
            Optional<CaptureAnchor> anchor) {
        return new CaptureDelivery(
                Kind.PRIVATE_RECIPIENT, Optional.of(recipient), identity,
                Optional.empty(), anchor, 0, Set.of(), false, false);
    }

    /** Delivery facts for one chat recipient copy. */
    public static CaptureDelivery chat(
            CaptureSubject recipient,
            Object identity,
            ChatContext chat,
            Optional<CaptureAnchor> anchor) {
        Objects.requireNonNull(chat, "chat");
        return new CaptureDelivery(
                Kind.CHAT, Optional.of(recipient), Optional.of(identity),
                Optional.of(chat), anchor, chat.onlinePlayers(), chat.recipients(),
                chat.allOnlineRecipients(), chat.intrinsicVanillaBroadcast());
    }

    /** Delivery facts for one public announcement copy. */
    public static CaptureDelivery announcement(
            CaptureSubject recipient,
            Object identity,
            Set<UUID> recipients,
            int onlinePlayers,
            boolean allOnlineRecipients,
            boolean intrinsicPublic) {
        return new CaptureDelivery(
                Kind.ANNOUNCEMENT, Optional.of(recipient), Optional.of(identity),
                Optional.empty(), Optional.empty(), onlinePlayers, recipients,
                allOnlineRecipients, intrinsicPublic);
    }
}
