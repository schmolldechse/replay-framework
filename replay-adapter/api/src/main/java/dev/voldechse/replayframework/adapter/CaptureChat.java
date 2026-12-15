package dev.voldechse.replayframework.adapter;

import dev.voldechse.replayframework.api.recording.ChatKind;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Protocol-level chat metadata declared by one packet definition before the
 * delivery aggregator adds recipient coverage.
 *
 * @param kind the protocol form of the message
 * @param senderId the sender profile id, when known
 * @param senderName the sender name, when known
 * @param chatTypeKey the bound chat type key, or {@code "direct"}
 * @param vanillaPrivateType whether the type/overlay is explicitly private
 * @param intrinsicPublic whether this is an intrinsically public vanilla broadcast
 */
public record CaptureChat(
        ChatKind kind,
        Optional<UUID> senderId,
        Optional<String> senderName,
        String chatTypeKey,
        boolean vanillaPrivateType,
        boolean intrinsicPublic) {

    /** Validates the chat metadata. */
    public CaptureChat {
        Objects.requireNonNull(kind, "kind");
        senderId = Objects.requireNonNull(senderId, "senderId");
        senderName = Objects.requireNonNull(senderName, "senderName");
        Objects.requireNonNull(chatTypeKey, "chatTypeKey");
    }
}
