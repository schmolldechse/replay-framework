package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound;

import dev.voldechse.replayframework.adapter.packet.PacketDescriptor.PlaybackScope;
import dev.voldechse.replayframework.adapter.packet.PacketDisposition;

/** What the framework is meant to do with one packet, stated apart from the adapters' tables. */
public record ExpectedPacket(
        String typeName,
        PacketDisposition disposition,
        boolean capturedFromTraffic,
        boolean replayable,
        boolean checkpointRelevant,
        PlaybackScope playbackScope) {

    /** Belongs to the connection; never recorded. */
    public static ExpectedPacket control(String identifier) {
        return new ExpectedPacket(
                typeName(identifier),
                PacketDisposition.CONTROL,
                false,
                false,
                false,
                PlaybackScope.UNSAFE);
    }

    /** State; restored by checkpoints unless it belongs to the viewer. */
    public static ExpectedPacket stateful(String identifier, PlaybackScope scope) {
        return new ExpectedPacket(
                typeName(identifier),
                PacketDisposition.STATEFUL,
                scope != PlaybackScope.VIEWER_LOCAL,
                true,
                scope != PlaybackScope.VIEWER_LOCAL,
                scope);
    }

    /** State of the recipient, recorded in the player's track. */
    public static ExpectedPacket recipientState(String identifier) {
        return new ExpectedPacket(
                typeName(identifier),
                PacketDisposition.STATEFUL,
                true,
                true,
                false,
                PlaybackScope.VIEWER_LOCAL);
    }

    /** State the scene brings along and no observer delivers. */
    public static ExpectedPacket localDistributionStateful(String identifier) {
        return new ExpectedPacket(
                typeName(identifier),
                PacketDisposition.STATEFUL,
                false,
                true,
                true,
                PlaybackScope.SAFE);
    }

    /** Something that happens once. */
    public static ExpectedPacket ephemeral(String identifier, PlaybackScope scope) {
        return new ExpectedPacket(
                typeName(identifier),
                PacketDisposition.EPHEMERAL,
                scope != PlaybackScope.VIEWER_LOCAL,
                true,
                false,
                scope);
    }

    /** Data the capture policy decides about. */
    public static ExpectedPacket configurable(String identifier, PlaybackScope scope) {
        return new ExpectedPacket(
                typeName(identifier),
                PacketDisposition.CONFIGURABLE,
                true,
                true,
                false,
                scope);
    }

    private static String typeName(String identifier) {
        return "play.clientbound.minecraft:" + identifier;
    }
}
