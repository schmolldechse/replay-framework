package dev.voldechse.replayframework.core.recording.track;

import dev.voldechse.replayframework.api.recording.ReplayBudget;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.checkpoint.StatePart;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import dev.voldechse.replayframework.format.track.TrackSpec;
import dev.voldechse.replayframework.format.track.subject.Presence;
import dev.voldechse.replayframework.format.track.type.SubjectTrack;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalLong;

/** Writes the track of one subject and when the subject was part of the recording. */
final class SubjectTrackWriter extends TrackWriter {

    private static final long ABSENT = -1L;

    private final SubjectTrack subject;
    private final List<Presence> presence = new ArrayList<>();
    private long presentSince = ABSENT;

    SubjectTrackWriter(SubjectTrack subject, Path workspace, String adapterId, ReplayBudget budget)
            throws IOException {
        super(subject, workspace, adapterId, budget);
        this.subject = subject;
    }

    /**
     * The subject became part of the recording or left it. Repeating what is
     * already known changes nothing.
     */
    void presence(boolean present, long elapsedNanos) {
        if (present && presentSince == ABSENT) {
            presentSince = elapsedNanos;
        } else if (!present && presentSince != ABSENT) {
            presence.add(new Presence(presentSince, OptionalLong.of(Math.max(elapsedNanos, presentSince))));
            presentSince = ABSENT;
        }
    }

    /** A subject whose state a barrier holds is part of the recording at the barrier. */
    @Override
    List<RawPacketFrame> writeBarrier(
            BarrierTimeline.Barrier barrier, List<StatePart> state, List<RawPacketFrame> window)
            throws IOException {
        if (!state.isEmpty()) {
            presence(true, barrier.elapsedNanos());
        }
        return super.writeBarrier(barrier, state, window);
    }

    @Override
    TrackSpec sealedSpec() {
        List<Presence> intervals = new ArrayList<>(presence);
        if (presentSince != ABSENT) {
            intervals.add(new Presence(presentSince, OptionalLong.empty()));
        }
        return subject.withPresence(intervals);
    }
}
