package dev.voldechse.replayframework.storage.identity;

import java.util.Objects;
import java.util.UUID;

/**
 * Identifies one store, which is one place that holds replays: a directory, a
 * prefix in a bucket, a path on an SFTP server.
 *
 * @param value the identity
 */
public record StoreId(UUID value) {

    /** Validates the identity. */
    public StoreId {
        Objects.requireNonNull(value, "value");
    }

    /** Creates an identity no other store has. */
    public static StoreId random() {
        return new StoreId(UUID.randomUUID());
    }

    /**
     * @param text the text form of an identity
     * @throws IllegalArgumentException when the text is no UUID
     */
    public static StoreId parse(String text) {
        return new StoreId(UUID.fromString(Objects.requireNonNull(text, "text")));
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
