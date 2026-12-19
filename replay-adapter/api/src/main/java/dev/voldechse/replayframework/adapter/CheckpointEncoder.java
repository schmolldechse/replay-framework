package dev.voldechse.replayframework.adapter;

import dev.voldechse.replayframework.api.recording.ScoreboardSource;
import dev.voldechse.replayframework.api.recording.RecordingScope;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.track.TrackSubject;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletionStage;
import java.util.function.Supplier;

/**
 * Adapter port for creating the checkpoint of one barrier, the initial one
 * included.
 *
 * <p>A checkpoint is taken over a window. The adapter detaches what cannot be
 * spread at the {@link CheckpointCapture#opening() opening point}, then reads
 * the rest, such as the chunks, over the following ticks within a tick
 * budget, and ends the window at the {@link CheckpointCapture#closing()
 * closing point}. The core folds every frame of the window into the
 * checkpoint, so it describes the state at the closing point.</p>
 */
public interface CheckpointEncoder {

    /**
     * Captures one checkpoint.
     *
     * @param request validated checkpoint request
     * @return stage completed with the checkpoint frames and their window, or exceptionally
     */
    CompletionStage<CheckpointCapture> capture(CheckpointRequest request);

    /**
     * Immutable input for one checkpoint operation.
     *
     * @param scope what the checkpoint covers, as the watch's coverage when it was asked for
     * @param scoreboard the scoreboard the recording records
     * @param subjects the subjects whose state the recording keeps, asked for when the
     *                 checkpoint opens: its state is the subjects' state, no other
     */
    record CheckpointRequest(
            RecordingScope scope, ScoreboardSource scoreboard, Supplier<Set<TrackSubject>> subjects) {

        /** Creates a request for a recording of the main scoreboard that keeps no subject's state. */
        public CheckpointRequest(RecordingScope scope) {
            this(scope, ScoreboardSource.mainBoard(), Set::of);
        }

        /** Validates the request. */
        public CheckpointRequest {
            Objects.requireNonNull(scope, "scope");
            Objects.requireNonNull(scoreboard, "scoreboard");
            Objects.requireNonNull(subjects, "subjects");
        }
    }

    /** Ordered process-clock point in capture publication order. */
    record CapturePoint(long captureTimeNanos, long serverTick, int sequence) {
        public CapturePoint {
            if (serverTick < 0L) {
                throw new IllegalArgumentException("serverTick must not be negative");
            }
            if (sequence < 0) {
                throw new IllegalArgumentException("sequence must not be negative");
            }
        }
    }

    /**
     * Immutable checkpoint frames paired with the window they were taken over.
     *
     * <p>The frames carry no meaningful time: the core stamps them with the
     * barrier's time when it folds in the frames the window captured.</p>
     *
     * @param opening the point at which the state that cannot be spread was detached
     * @param closing the point at which the window ended; the checkpoint describes the state here
     * @param initializationFrames the scene: what a client needs to join it
     * @param subjects the complete state of every subject in the scope at the
     *                 opening point; each becomes the checkpoint of its state track
     * @param blockStates the state of every block in the scope with state the
     *                    scene does not show, per world; each becomes the
     *                    checkpoint of that world's block state track
     */
    record CheckpointCapture(
            CapturePoint opening,
            CapturePoint closing,
            List<RawPacketFrame> initializationFrames,
            List<SubjectState> subjects,
            List<BlockStates> blockStates) {

        public CheckpointCapture {
            Objects.requireNonNull(opening, "opening");
            Objects.requireNonNull(closing, "closing");
            Objects.requireNonNull(initializationFrames, "initializationFrames");
            List<RawPacketFrame> copied = new ArrayList<>(initializationFrames.size());
            for (RawPacketFrame frame : initializationFrames) {
                copied.add(Objects.requireNonNull(frame, "initializationFrames contains null"));
            }
            initializationFrames = List.copyOf(copied);
            subjects = List.copyOf(Objects.requireNonNull(subjects, "subjects"));
            blockStates = List.copyOf(Objects.requireNonNull(blockStates, "blockStates"));
        }
    }

    /**
     * The state of the blocks of one world at a checkpoint's opening point.
     *
     * @param world the world key
     * @param frames one or more packets per block
     */
    record BlockStates(String world, List<RawPacketFrame> frames) {
        public BlockStates {
            Objects.requireNonNull(world, "world");
            frames = List.copyOf(Objects.requireNonNull(frames, "frames"));
        }
    }

    /**
     * The complete state of one subject at a checkpoint's opening point.
     *
     * @param subject the subject
     * @param frames the packets a client needs to know the subject's state;
     *               they belong to no world
     */
    record SubjectState(CaptureSubject subject, List<RawPacketFrame> frames) {
        public SubjectState {
            Objects.requireNonNull(subject, "subject");
            frames = List.copyOf(Objects.requireNonNull(frames, "frames"));
        }
    }
}
