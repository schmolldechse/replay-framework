package dev.voldechse.replayframework.adapter.paper.packet.clientbound;

import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.packet.PacketDisposition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.checkpoint.CheckpointRestore;
import java.util.Objects;

/** Immutable playback and checkpoint policy owned by one packet definition. */
public record PacketClassification(
        PacketDisposition disposition,
        boolean replayable,
        boolean checkpointRelevant,
        CheckpointRestore checkpointRestore,
        PacketDescriptor.PlaybackScope playbackScope) {

    public PacketClassification {
        Objects.requireNonNull(disposition, "disposition");
        Objects.requireNonNull(checkpointRestore, "checkpointRestore");
        Objects.requireNonNull(playbackScope, "playbackScope");
        if ((disposition == PacketDisposition.CONTROL
                        || disposition == PacketDisposition.UNSUPPORTED)
                && (replayable || checkpointRelevant)) {
            throw new IllegalArgumentException(
                    disposition + " packets cannot be replayable or checkpoint-relevant");
        }
        if (playbackScope == PacketDescriptor.PlaybackScope.UNSAFE && replayable) {
            throw new IllegalArgumentException("unsafe packets cannot be replayable");
        }
        if (playbackScope == PacketDescriptor.PlaybackScope.VIEWER_LOCAL
                && checkpointRelevant) {
            throw new IllegalArgumentException(
                    "viewer-local packets cannot be checkpoint-relevant");
        }
        if (checkpointRestore == CheckpointRestore.SNAPSHOT && !checkpointRelevant) {
            throw new IllegalArgumentException(
                    "snapshot-restored packets must be checkpoint-relevant");
        }
        if (!checkpointRelevant && checkpointRestore != CheckpointRestore.DELTA_ONLY) {
            throw new IllegalArgumentException(
                    "packets outside the checkpoint must be delta-only");
        }
    }

    public static PacketClassification stateful(PacketDescriptor.PlaybackScope scope) {
        boolean relevant = scope != PacketDescriptor.PlaybackScope.VIEWER_LOCAL;
        return new PacketClassification(
                PacketDisposition.STATEFUL,
                true,
                relevant,
                relevant ? CheckpointRestore.SNAPSHOT : CheckpointRestore.DELTA_ONLY,
                scope);
    }

    public static PacketClassification ephemeral(PacketDescriptor.PlaybackScope scope) {
        return new PacketClassification(
                PacketDisposition.EPHEMERAL,
                true,
                false,
                CheckpointRestore.DELTA_ONLY,
                scope);
    }

    public static PacketClassification configurable(PacketDescriptor.PlaybackScope scope) {
        return new PacketClassification(
                PacketDisposition.CONFIGURABLE,
                true,
                false,
                CheckpointRestore.DELTA_ONLY,
                scope);
    }

    public static PacketClassification control() {
        return new PacketClassification(
                PacketDisposition.CONTROL,
                false,
                false,
                CheckpointRestore.DELTA_ONLY,
                PacketDescriptor.PlaybackScope.UNSAFE);
    }

    public static PacketClassification unsupported() {
        return new PacketClassification(
                PacketDisposition.UNSUPPORTED,
                false,
                false,
                CheckpointRestore.DELTA_ONLY,
                PacketDescriptor.PlaybackScope.UNSAFE);
    }

    /**
     * Keeps the packet's replay meaning but declares that no checkpoint
     * generator writes it. It remains checkpoint-relevant, so a seek applies
     * it from the deltas after the checkpoint.
     */
    public PacketClassification deltaOnly() {
        return new PacketClassification(
                disposition, replayable, checkpointRelevant, CheckpointRestore.DELTA_ONLY, playbackScope);
    }
}
