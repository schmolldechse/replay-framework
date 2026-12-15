package dev.voldechse.replayframework.adapter.paper.checkpoint;

import java.util.Objects;
import java.util.Set;

/**
 * The checkpoint state a version's snapshot source can generate.
 *
 * <p>The set holds Minecraft identifiers, not numeric packet IDs. The
 * assembler checks it against every descriptor whose
 * {@code checkpointRestore} is {@code SNAPSHOT} at adapter start, so a
 * declared checkpoint state without a generator fails before a recording can
 * depend on it.</p>
 */
public record CheckpointCoverage(Set<String> identifiers) {

    public CheckpointCoverage {
        identifiers = Set.copyOf(Objects.requireNonNull(identifiers, "identifiers"));
        for (String identifier : identifiers) {
            Objects.requireNonNull(identifier, "identifier");
            if (!identifier.startsWith("minecraft:")
                    || identifier.length() == "minecraft:".length()) {
                throw new IllegalArgumentException(
                        "checkpoint coverage identifier must be a Minecraft identifier: " + identifier);
            }
        }
    }

    public static CheckpointCoverage of(String... identifiers) {
        Objects.requireNonNull(identifiers, "identifiers");
        return new CheckpointCoverage(Set.of(identifiers));
    }

    /** Whether the snapshot source generates the descriptor with this identifier. */
    public boolean generates(String identifier) {
        return identifiers.contains(Objects.requireNonNull(identifier, "identifier"));
    }
}
