package dev.voldechse.replayframework.adapter.capture;

import dev.voldechse.replayframework.format.track.subject.TrackSubject;
import java.util.Objects;
import java.util.Optional;

/**
 * The subject whose state a packet describes: a player whose own connection
 * received it, or an entity whose inventory was read. A recording keeps such
 * packets in the subject's track instead of the scene.
 *
 * @param subject the subject
 * @param label the name a person gave the subject: a player's name or the
 *              custom name of an entity; empty when nobody named it
 * @param type the type of an entity, such as {@code minecraft:chest_minecart};
 *             empty for a player
 */
public record CaptureSubject(TrackSubject subject, String label, Optional<String> type) {

    public CaptureSubject {
        Objects.requireNonNull(subject, "subject");
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(type, "type");
    }

    /** Creates the subject of a player, or of any subject that has no type. */
    public CaptureSubject(TrackSubject subject, String label) {
        this(subject, label, Optional.empty());
    }
}
