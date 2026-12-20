package dev.voldechse.replayframework.format.track;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * The state track of one subject. It holds only state that the scene does not
 * show, such as a player's inventory or a chested entity's contents, and the
 * intervals in which the subject was part of the recording.
 *
 * @param id the replay-unique track identifier
 * @param subject the subject identity and display metadata
 * @param presence when the subject was part of the recording, in time order and apart
 */
public record SubjectStateTrack(TrackId id, SubjectSpec subject, List<Presence> presence) implements TrackSpec {

    /** Validates the track identifier, subject metadata and presence intervals. */
    public SubjectStateTrack {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(subject, "subject");
        presence = List.copyOf(Objects.requireNonNull(presence, "presence"));
        for (int index = 1; index < presence.size(); index++) {
            Presence previous = presence.get(index - 1);
            Presence current = presence.get(index);
            if (previous.untilNanos().isEmpty()
                    || current.fromNanos() < previous.untilNanos().getAsLong()) {
                throw new IllegalArgumentException("presence intervals must be in time order and apart");
            }
        }
    }

    @Override
    public TrackTypeId type() {
        return TrackTypeId.SUBJECT_STATE;
    }

    @Override
    public TrackKey key() {
        return TrackKey.subject(subject.id());
    }

    @Override
    public WorldScope worldScope() {
        return WorldScope.NoWorld.INSTANCE;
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
    public SubjectStateTrack withPresence(List<Presence> next) {
        return new SubjectStateTrack(id, subject, next);
    }
}
