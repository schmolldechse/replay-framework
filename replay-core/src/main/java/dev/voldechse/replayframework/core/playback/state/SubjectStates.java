package dev.voldechse.replayframework.core.playback.state;

import dev.voldechse.replayframework.adapter.playback.scene.SubjectStateDecoder;
import dev.voldechse.replayframework.api.playback.RecordedEntity;
import dev.voldechse.replayframework.api.playback.RecordedSubject;
import dev.voldechse.replayframework.api.playback.SubjectState;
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
 * The states of the subjects of one playback, read from their tracks.
 *
 * <p>A subject has a state only while the recording kept it: outside every
 * interval of the track's presence there is none, and within an interval only
 * what the recording wrote since it began counts.</p>
 */
public final class SubjectStates extends StateTracks<SubjectTrack, RecordedSubject> {

    private final SubjectStateDecoder decoder;

    public SubjectStates(ReplayManifest manifest, SubjectStateDecoder decoder, Opener opener) {
        super(SubjectTrack.class, manifest, opener);
        this.decoder = Objects.requireNonNull(decoder, "decoder");
    }

    /** The state of a subject at a playback position. */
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
        return decoder.decodeState(subject, frames);
    }

    /** Adds its subject to an entity, when the recording has a track for it. */
    public RecordedEntity withSubject(RecordedEntity entity) {
        for (SubjectTrack track : tracks()) {
            TrackSubject subject = track.subject().identity();
            if (subject.id().equals(entity.id())) {
                return entity.withSubject(Optional.of(new RecordedSubject(
                        subject.kind() == TrackSubject.Kind.PLAYER
                                ? RecordedSubject.Kind.PLAYER
                                : RecordedSubject.Kind.ENTITY,
                        subject.id())));
            }
        }
        return entity;
    }
}
