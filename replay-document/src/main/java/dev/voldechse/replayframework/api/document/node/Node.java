package dev.voldechse.replayframework.api.document.node;

import dev.voldechse.replayframework.api.document.Codec;
import dev.voldechse.replayframework.api.document.DocumentException;

/**
 * One value of a document tree: an object ({@link Document}), an array
 * ({@link ArrayNode}), a scalar ({@link ValueNode}) or null ({@link NullNode}).
 *
 * <p>The tree knows no format. A {@code format.DocumentFormat} turns it into
 * text and back; today that format is JSON. Every node is immutable and may be shared
 * between threads.</p>
 */
public sealed interface Node permits Document, ArrayNode, ValueNode, NullNode {

    /** What a node holds. */
    enum Kind {
        /** a {@link Document} */
        OBJECT,
        /** an {@link ArrayNode} */
        ARRAY,
        /** a {@link StringNode} */
        STRING,
        /** a {@link NumberNode} */
        NUMBER,
        /** a {@link BooleanNode} */
        BOOLEAN,
        /** the {@link NullNode} */
        NULL;

        /** {@return the kind in lower case, as used in error messages} */
        public String label() {
            return switch (this) {
                case OBJECT -> "object";
                case ARRAY -> "array";
                case STRING -> "string";
                case NUMBER -> "number";
                case BOOLEAN -> "boolean";
                case NULL -> "null";
            };
        }
    }

    /** {@return what this node holds} */
    Kind kind();

    /** {@return whether this node is the {@link NullNode}} */
    default boolean isNull() {
        return this == NullNode.INSTANCE;
    }

    /**
     * Decodes this node.
     *
     * @param codec the codec of the expected type
     * @param <T> the type
     * @return the value
     * @throws DocumentException when the node does not fit the codec
     */
    default <T> T decode(Codec<T> codec) {
        return codec.decode(this);
    }
}
