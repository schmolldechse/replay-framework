package dev.voldechse.replayframework.api.metadata.editor;

import java.util.Objects;
import java.util.Optional;

/**
 * One field of a proposal.
 *
 * @param field {@code title}, {@code description} or the namespaced key of a
 *              custom value
 * @param before the value now: plain text for title and description, JSON for
 *               custom values; empty when the key has no value
 * @param after the value to write, in the same form; empty when the key is
 *              removed
 */
public record MetadataFieldChange(String field, Optional<String> before, Optional<String> after) {

    /** Checks. */
    public MetadataFieldChange {
        Objects.requireNonNull(field, "field");
        Objects.requireNonNull(before, "before");
        Objects.requireNonNull(after, "after");
    }
}
