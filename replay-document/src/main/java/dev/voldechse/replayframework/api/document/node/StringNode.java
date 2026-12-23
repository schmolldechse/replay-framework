package dev.voldechse.replayframework.api.document.node;

import java.util.Objects;

/**
 * A string.
 *
 * @param value the text
 */
public record StringNode(String value) implements ValueNode {

    /** Rejects {@code null}; use {@link NullNode} for a missing value. */
    public StringNode {
        Objects.requireNonNull(value, "value");
    }

    /**
     * {@return the node}
     *
     * @param value the text
     */
    public static StringNode of(String value) {
        return new StringNode(value);
    }

    @Override
    public Kind kind() {
        return Kind.STRING;
    }
}
