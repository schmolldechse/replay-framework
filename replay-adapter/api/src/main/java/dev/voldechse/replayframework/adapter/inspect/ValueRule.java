package dev.voldechse.replayframework.adapter.inspect;

import dev.voldechse.replayframework.api.diagnostics.inspect.PacketField;
import java.util.Optional;

/**
 * Describes values that reading their fields would not explain, for example a
 * reference into a registry. Adapters add rules for the types of their
 * version; every other value is walked field by field.
 */
@FunctionalInterface
public interface ValueRule {

    /**
     * Describes a value this rule knows.
     *
     * @param name name of the field that holds the value
     * @param value the value, never {@code null}
     * @param walk builds the node
     * @return the node, or empty for values of other types
     */
    Optional<PacketField> describe(String name, Object value, FieldWalker.Walk walk);
}
