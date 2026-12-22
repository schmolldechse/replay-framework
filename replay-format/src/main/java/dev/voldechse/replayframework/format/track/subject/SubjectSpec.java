package dev.voldechse.replayframework.format.track.subject;

import dev.voldechse.replayframework.api.document.Codec;
import dev.voldechse.replayframework.api.document.codec.Codecs;
import dev.voldechse.replayframework.api.document.codec.UnionCodec;
import dev.voldechse.replayframework.api.document.codec.reflect.RecordCodec;
import dev.voldechse.replayframework.format.track.TrackValidation;
import java.util.Objects;
import java.util.UUID;

/**
 * Who or what the state of a
 * {@link dev.voldechse.replayframework.format.track.type.SubjectTrack} belongs
 * to. Each kind has only the values that exist for it.
 */
public sealed interface SubjectSpec {

    /** How a subject is written: an object whose {@code kind} says which one it is. */
    Codec<SubjectSpec> CODEC = UnionCodec.builder(SubjectSpec.class)
            .discriminator("kind")
            .variant(TrackSubject.Kind.PLAYER.label(), Player.class, codec(Player.class))
            .variant(TrackSubject.Kind.ENTITY.label(), Entity.class, codec(Entity.class))
            .build();

    /** The UUID of the subject. */
    UUID id();

    /** The name a person gave the subject; empty when it has none. */
    String name();

    /** What identifies the subject. */
    TrackSubject identity();

    /**
     * A player.
     *
     * @param id the profile ID
     * @param name the player's name
     */
    record Player(UUID id, String name) implements SubjectSpec {
        public Player {
            Objects.requireNonNull(id, "id");
            TrackValidation.requireName(name);
        }

        @Override
        public TrackSubject identity() {
            return TrackSubject.player(id);
        }
    }

    /**
     * An entity that is no player.
     *
     * @param id the entity's UUID
     * @param type the namespaced entity type, such as {@code minecraft:donkey}
     * @param name the custom name of the entity; empty when it has none
     */
    record Entity(UUID id, String type, String name) implements SubjectSpec {
        public Entity {
            Objects.requireNonNull(id, "id");
            TrackValidation.requireIdentifier(type, "entity type");
            TrackValidation.requireName(name);
        }

        @Override
        public TrackSubject identity() {
            return TrackSubject.entity(id);
        }
    }

    private static <R extends Record> Codec<R> codec(Class<R> type) {
        return RecordCodec.builder(type).codec(UUID.class, TrackValidation.CANONICAL_UUID).build();
    }
}
