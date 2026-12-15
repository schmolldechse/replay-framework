package dev.voldechse.replayframework.api.recording;

import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Safe, platform-neutral facts about one captured chat message.
 *
 * <p>Instances are created by the runtime and passed to
 * {@link CapturePolicy#chatVisibility()}. The predicate runs on the capture
 * thread and must be non-blocking and must not perform Bukkit, network or
 * database operations.</p>
 *
 * @param senderId the sender's profile id, when known
 * @param senderName the displayed sender name, when known
 * @param kind the protocol form of the message
 * @param text the visible text
 * @param chatTypeKey the bound chat type identifier, or {@code "direct"}
 * @param recipients all recipient connections that received this message
 * @param onlinePlayers number of online players at the sending tick
 * @param allOnlineRecipients whether every online player received the message
 * @param vanillaPrivateType whether the chat type is an explicitly private
 *                            vanilla type or a one-player overlay
 * @param intrinsicVanillaBroadcast whether the message is an intrinsically
 *                                   public vanilla server broadcast
 */
public record ChatContext(
        Optional<UUID> senderId,
        Optional<String> senderName,
        ChatKind kind,
        String text,
        String chatTypeKey,
        Set<UUID> recipients,
        int onlinePlayers,
        boolean allOnlineRecipients,
        boolean vanillaPrivateType,
        boolean intrinsicVanillaBroadcast) {

    /** Validates and freezes the chat facts. */
    public ChatContext {
        senderId = Objects.requireNonNull(senderId, "senderId");
        senderName = Objects.requireNonNull(senderName, "senderName");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(chatTypeKey, "chatTypeKey");
        recipients = Set.copyOf(Objects.requireNonNull(recipients, "recipients"));
        if (onlinePlayers < 0) {
            throw new IllegalArgumentException("onlinePlayers must not be negative");
        }
    }
}
