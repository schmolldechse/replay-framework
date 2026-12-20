package dev.voldechse.replayframework.format.track;

import java.util.Objects;

/**
 * Identity and display metadata of a subject whose state a
 * {@link SubjectStateTrack} records. Each kind carries only the fields that
 * exist for it.
 */
public sealed interface SubjectSpec permits SubjectSpec.Player, SubjectSpec.Entity {

    /** The kind and UUID that identify the subject. */
    TrackSubject id();

    /** The name a person reads; empty when nobody named the subject. */
    String name();

    /** A player subject, identified by its profile UUID. */
    record Player(TrackSubject id, String name) implements SubjectSpec {
        public Player {
            Objects.requireNonNull(id, "id");
            if (id.kind() != TrackSubject.Kind.PLAYER) {
                throw new IllegalArgumentException("a player subject needs a player identity");
            }
            name = TrackValidation.requireName(name);
        }
    }

    /**
     * A non-player entity subject, identified by its entity UUID.
     *
     * @param id the entity identity
     * @param type the namespaced entity type, such as {@code minecraft:donkey}
     * @param name the custom name of the entity; empty when it has none
     */
    record Entity(TrackSubject id, String type, String name) implements SubjectSpec {
        public Entity {
            Objects.requireNonNull(id, "id");
            if (id.kind() != TrackSubject.Kind.ENTITY) {
                throw new IllegalArgumentException("an entity subject needs an entity identity");
            }
            type = TrackValidation.requireIdentifier(type, "entity type");
            name = TrackValidation.requireName(name);
        }
    }

    /** Creates a player subject. */
    static Player player(TrackSubject id, String name) {
        return new Player(id, name);
    }

    /** Creates an entity subject. */
    static Entity entity(TrackSubject id, String type, String name) {
        return new Entity(id, type, name);
    }
}
