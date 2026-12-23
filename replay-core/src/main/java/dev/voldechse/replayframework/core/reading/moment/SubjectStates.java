package dev.voldechse.replayframework.core.reading.moment;

import dev.voldechse.replayframework.adapter.content.RecordedContent;
import dev.voldechse.replayframework.api.replay.content.RecordedSubject;
import dev.voldechse.replayframework.api.replay.content.SubjectState;
import dev.voldechse.replayframework.core.reading.track.PositionReaders;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.track.subject.TrackSubject;
import dev.voldechse.replayframework.format.track.type.SubjectTrack;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;

/**
 * The states of the subjects of one replay, read from their tracks.
 *
 * <p>A subject has a state only while the recording kept it: outside every
 * interval of the track's presence there is none, and within an interval only
 * what the recording wrote since it began counts.</p>
 */
public final class SubjectStates extends StateTracks<SubjectTrack, RecordedSubject> {

    private final RecordedContent content;

    /**
     * @param manifest the replay
     * @param content understands its frames
     * @param positions reads its tracks
     */
    public SubjectStates(ReplayManifest manifest, RecordedContent content, PositionReaders positions) {
        super(SubjectTrack.class, manifest, positions);
        this.content = Objects.requireNonNull(content, "content");
    }

    /** The subject a track is about, as the public API names it. */
    public static RecordedSubject recorded(TrackSubject subject) {
        return subject.kind() == TrackSubject.Kind.PLAYER
                ? RecordedSubject.player(subject.id())
                : RecordedSubject.entity(subject.id());
    }

    /** The state of a subject at a position. */
    public Optional<SubjectState> state(RecordedSubject subject, Duration position) throws IOException {
        TrackSubject.Kind kind = subject.kind() == RecordedSubject.Kind.PLAYER
                ? TrackSubject.Kind.PLAYER
                : TrackSubject.Kind.ENTITY;
        return state(SubjectTrack.key(new TrackSubject(kind, subject.id())), subject, position);
    }

    @Override
    protected OptionalLong since(SubjectTrack track, long positionNanos) {
        return track.presenceAt(positionNanos)
                .map(presence -> OptionalLong.of(presence.fromNanos()))
                .orElseGet(OptionalLong::empty);
    }

    @Override
    protected Optional<SubjectState> decode(RecordedSubject subject, List<RawPacketFrame> frames) {
        return content.subject(subject, frames);
    }
}
