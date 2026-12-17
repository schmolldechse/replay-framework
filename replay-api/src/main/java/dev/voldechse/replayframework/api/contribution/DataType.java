package dev.voldechse.replayframework.api.contribution;

import java.util.Objects;
import net.kyori.adventure.key.Key;

/**
 * One kind of data of a plugin. The version is stored with a recording; a
 * plugin reads every version up to its own.
 *
 * @param key the namespaced key
 * @param version the version values are written with, from one up
 * @param codec writes and reads a value
 * @param <T> the value
 * @since 1.0
 */
public record DataType<T>(Key key, int version, DataCodec<T> codec) {

    /** Validates the values. */
    public DataType {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(codec, "codec");
        if (version < 1) {
            throw new IllegalArgumentException("version must be positive");
        }
    }

    /**
     * @param key the namespaced key
     * @param version the version written
     * @param codec writes and reads a value
     * @param <T> the value
     * @return the type
     * @since 1.0
     */
    public static <T> DataType<T> of(Key key, int version, DataCodec<T> codec) {
        return new DataType<>(key, version, codec);
    }
}
