package dev.voldechse.replayframework.format.track.type;

import dev.voldechse.replayframework.api.document.codec.reflect.RecordCodec;
import dev.voldechse.replayframework.format.track.TrackId;
import dev.voldechse.replayframework.format.track.TrackKey;
import dev.voldechse.replayframework.format.track.TrackSpec;
import dev.voldechse.replayframework.format.track.TrackType;
import dev.voldechse.replayframework.format.track.subject.Presence;
import dev.voldechse.replayframework.format.track.subject.SubjectSpec;
import dev.voldechse.replayframework.format.track.subject.TrackSubject;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * The state of one subject that the scene does not show, such as a player's
 * inventory or the contents of a chested entity, and when the subject was
 * part of the recording.
 *
 * @param id the identifier of the track
 * @param subject who or what the state belongs to
 * @param presence when the subject was part of the recording, in time order and apart
 */
public record SubjectTrack(TrackId id, SubjectSpec subject, List<Presence> presence) implements TrackSpec {

    /** The type of these tracks. */
    public static final TrackType<SubjectTrack> TYPE = new TrackType<>(
            "replay:subject", SubjectTrack.class,
            RecordCodec.builder(SubjectTrack.class)
                    .codec(TrackId.class, TrackId.CODEC)
                    .codec(SubjectSpec.class, SubjectSpec.CODEC)
                    .codec(Presence.class, Presence.CODEC)
                    .build(),
            TrackType.Content.STATE);

    /** Validates the order of the presence. */
    public SubjectTrack {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(subject, "subject");
        presence = List.copyOf(Objects.requireNonNull(presence, "presence"));
        for (int index = 1; index < presence.size(); index++) {
            Presence previous = presence.get(index - 1);
            if (previous.untilNanos().isEmpty()
                    || presence.get(index).fromNanos() < previous.untilNanos().getAsLong()) {
                throw new IllegalArgumentException("presence intervals must be in time order and apart");
            }
        }
    }

    /** The key of the track of a subject. */
    public static TrackKey key(TrackSubject subject) {
        return new TrackKey(TYPE, subject.kind().label() + "/" + subject.id());
    }

    @Override
    public TrackType<SubjectTrack> type() {
        return TYPE;
    }

    @Override
    public TrackKey key() {
        return key(subject.identity());
    }

    @Override
    public String displayName() {
        return TrackNames.subject(subject);
    }

    /** The interval of the presence that contains a replay time, when there is one. */
    public Optional<Presence> presenceAt(long nanos) {
        return presence.stream().filter(interval -> interval.contains(nanos)).findFirst();
    }

    /** This track with the given presence. */
    public SubjectTrack withPresence(List<Presence> next) {
        return new SubjectTrack(id, subject, next);
    }
}
