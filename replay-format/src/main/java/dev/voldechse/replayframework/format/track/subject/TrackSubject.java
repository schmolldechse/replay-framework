package dev.voldechse.replayframework.format.track.subject;

import java.util.Objects;
import java.util.UUID;

/**
 * What identifies something with state of its own that a
 * {@link dev.voldechse.replayframework.format.track.type.SubjectTrack}
 * records: a player, or an entity with an inventory.
 *
 * @param kind what the subject is
 * @param id the subject's UUID: a player's profile ID or an entity's UUID
 */
public record TrackSubject(Kind kind, UUID id) {

    /** Validates the subject identity. */
    public TrackSubject {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(id, "id");
    }

    /** Creates the subject of a player. */
    public static TrackSubject player(UUID profileId) {
        return new TrackSubject(Kind.PLAYER, profileId);
    }

    /** Creates the subject of an entity. */
    public static TrackSubject entity(UUID entityId) {
        return new TrackSubject(Kind.ENTITY, entityId);
    }

    /** The kinds of subjects. */
    public enum Kind {
        /** A player, identified by its profile UUID. */
        PLAYER("player"),
        /** An entity that is no player, identified by its entity UUID. */
        ENTITY("entity");

        private final String label;

        Kind(String label) {
            this.label = label;
        }

        /** The name of the kind in a manifest. */
        public String label() {
            return label;
        }
    }
}
