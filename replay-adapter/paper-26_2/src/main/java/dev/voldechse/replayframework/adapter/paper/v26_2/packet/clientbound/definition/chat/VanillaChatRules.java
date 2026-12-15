package dev.voldechse.replayframework.adapter.paper.v26_2.packet.clientbound.definition.chat;

import java.util.List;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;

/**
 * Protocol facts about chat types and vanilla system broadcasts.
 *
 * <p>The protocol has no public flag. A vanilla chat type is only checked for
 * an explicitly private type; it never makes plugin channel chat public.
 * These facts feed the delivery aggregator and the recording's chat policy.</p>
 */
final class VanillaChatRules {

    /**
     * Translation keys of vanilla system messages the server broadcasts to
     * everyone. Other content, including plugin plain text, needs recipient
     * coverage or an explicit policy.
     */
    private static final List<String> PUBLIC_SYSTEM_KEY_PREFIXES = List.of(
            "death.",
            "multiplayer.player.joined",
            "multiplayer.player.left",
            "chat.type.advancement.");

    private VanillaChatRules() {}

    /** Whether the chat type is an explicitly private vanilla command/team type. */
    static boolean isPrivateType(ChatType.Bound chatType) {
        return chatType.chatType().is(ChatType.MSG_COMMAND_INCOMING)
                || chatType.chatType().is(ChatType.MSG_COMMAND_OUTGOING)
                || chatType.chatType().is(ChatType.TEAM_MSG_COMMAND_INCOMING)
                || chatType.chatType().is(ChatType.TEAM_MSG_COMMAND_OUTGOING);
    }

    /** Whether a system message is an intrinsically public vanilla broadcast. */
    static boolean isPublicSystemMessage(Component content, boolean overlay) {
        if (overlay || !(content.getContents() instanceof TranslatableContents translatable)) {
            return false;
        }
        String key = translatable.getKey();
        return PUBLIC_SYSTEM_KEY_PREFIXES.stream().anyMatch(key::startsWith);
    }

    /** A stable neutral key for a bound chat type. */
    static String chatTypeKey(ChatType.Bound chatType) {
        return chatType.chatType().unwrapKey()
                .map(key -> key.identifier().toString())
                .orElse("direct");
    }
}