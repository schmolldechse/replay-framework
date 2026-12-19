package dev.voldechse.replayframework.studio.command;

import dev.voldechse.replayframework.api.failure.FeatureUnavailableException;
import dev.voldechse.replayframework.api.failure.ReplayException;
import dev.voldechse.replayframework.api.failure.ReplayStorageException;
import dev.voldechse.replayframework.api.metadata.MetadataConflictException;
import dev.voldechse.replayframework.api.metadata.editor.ProposalNotFoundException;
import dev.voldechse.replayframework.api.playback.ViewerBusyException;
import dev.voldechse.replayframework.api.playback.ViewerPlacementException;
import dev.voldechse.replayframework.api.recording.RecordingFailedException;
import dev.voldechse.replayframework.api.replay.CorruptReplayException;
import dev.voldechse.replayframework.api.replay.IncompatibleReplayException;
import dev.voldechse.replayframework.api.replay.ReplayNotFoundException;
import dev.voldechse.replayframework.api.replay.ReplayStateException;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.translation.Argument;

/** What a sender is told about each failure the framework reports. */
final class FailureMessages {
    private FailureMessages() {
    }

    static Component of(ReplayException failure) {
        return switch (failure) {
            case ReplayNotFoundException ignored -> message("replay-studio.failure.replay-not-found.error");
            case ReplayStateException ignored -> message("replay-studio.failure.replay-state.error");
            case IncompatibleReplayException incompatible ->
                    reason("replay-studio.failure.replay-incompatible.error", incompatible.compatibility().describe());
            case CorruptReplayException ignored -> message("replay-studio.failure.replay-corrupt.error");
            case ReplayStorageException ignored -> message("replay-studio.failure.storage.error");
            case RecordingFailedException recording -> reason("replay-studio.failure.recording.error", recording.code().name());
            case MetadataConflictException ignored -> message("replay-studio.failure.metadata-conflict.error");
            case ProposalNotFoundException ignored -> message("replay-studio.failure.proposal-not-found.error");
            case ViewerBusyException ignored -> message("replay-studio.failure.viewer-busy.error");
            case ViewerPlacementException placement -> reason("replay-studio.failure.viewer-placement.error", placement.getMessage());
            case FeatureUnavailableException unavailable -> reason("replay-studio.failure.unavailable.error", unavailable.getMessage());
            default -> reason("replay-studio.failure.other.error", failure.getMessage());
        };
    }

    private static Component message(String key) {
        return Component.translatable(key);
    }

    private static Component reason(String key, String reason) {
        return Component.translatable(key, Argument.string("reason", reason));
    }
}
