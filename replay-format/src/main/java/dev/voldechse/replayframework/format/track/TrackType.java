package dev.voldechse.replayframework.format.track;

import dev.voldechse.replayframework.api.document.Codec;
import dev.voldechse.replayframework.format.ReplayFeatures;
import java.util.Objects;
import java.util.Optional;

/**
 * A kind of track: what identifies it in the manifest, what its manifest
 * entry holds and what its frames are. Each {@link TrackSpec} class has one
 * as a constant, and
 * {@link dev.voldechse.replayframework.format.track.type.TrackTypes} lists
 * those a reader knows.
 *
 * <p>A track of a type that names an optional feature may be ignored by a
 * reader that does not know the type; every other type is part of what a
 * replay is.</p>
 *
 * @param id the stable, namespaced identifier, such as {@code replay:world}; never reused with another meaning
 * @param spec the class that describes the tracks of this type
 * @param fields how a description is written; the keys {@code type} and {@code feature} are the manifest's own
 * @param content what the frames of these tracks are
 * @param feature the feature these tracks belong to; empty for the types every replay may have
 * @param <T> the class that describes the tracks of this type
 */
public record TrackType<T extends TrackSpec>(
        String id, Class<T> spec, Codec<T> fields, Content content, Optional<String> feature) {

    /** What the frames of a track are. */
    public enum Content {
        /** Clientbound packets that a playback client applies as they are. */
        SCENE,
        /** Clientbound packets that describe state the scene does not show; read when asked for, never sent. */
        STATE,
        /** Data of the track type's own; its packet IDs mean nothing outside of it. */
        OWN
    }

    /** Validates the identifier and the feature name. */
    public TrackType {
        TrackValidation.requireIdentifier(id, "track type");
        Objects.requireNonNull(spec, "spec");
        Objects.requireNonNull(fields, "fields");
        Objects.requireNonNull(content, "content");
        feature.ifPresent(ReplayFeatures::requireName);
    }

    /** A type that belongs to no feature. */
    public TrackType(String id, Class<T> spec, Codec<T> fields, Content content) {
        this(id, spec, fields, content, Optional.empty());
    }

    @Override
    public String toString() {
        return id;
    }
}
