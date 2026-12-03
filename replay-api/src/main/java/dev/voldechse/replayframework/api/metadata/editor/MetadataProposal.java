package dev.voldechse.replayframework.api.metadata.editor;

import java.util.List;
import java.util.Objects;

/**
 * A change that waits for its confirmation.
 *
 * @param code confirms exactly this change, once
 * @param baseRevision revision the change was made to
 * @param changes what would be written, as the codecs of the keys read it
 */
public record MetadataProposal(String code, long baseRevision, List<MetadataFieldChange> changes) {

    /** Checks and copies. */
    public MetadataProposal {
        Objects.requireNonNull(code, "code");
        changes = List.copyOf(changes);
        if (changes.isEmpty()) {
            throw new IllegalArgumentException("a proposal must change something");
        }
    }
}
