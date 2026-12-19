package dev.voldechse.replayframework.api.diagnostics.inspect;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * A node of a decoded packet. The tree knows nothing about Minecraft: names,
 * types and values are text, so anything can show it.
 *
 * @param name field name, or the index or key within a list or map
 * @param type short type name
 * @param value the value as text, for fields that have one
 * @param children nested fields
 * @param truncated whether parts of this node were left out to bound its size
 */
public record PacketField(
        String name,
        String type,
        Optional<String> value,
        List<PacketField> children,
        boolean truncated) {

    /** Copies the children. */
    public PacketField {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(value, "value");
        children = List.copyOf(children);
    }
}
