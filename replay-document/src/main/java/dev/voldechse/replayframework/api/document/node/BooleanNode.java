package dev.voldechse.replayframework.api.document.node;

/** A boolean; {@link #TRUE} and {@link #FALSE} are the only instances. */
public enum BooleanNode implements ValueNode {
    /** {@code true} */
    TRUE,
    /** {@code false} */
    FALSE;

    /**
     * @param value the boolean
     * @return the node
     */
    public static BooleanNode of(boolean value) {
        return value ? TRUE : FALSE;
    }

    /** @return the boolean */
    public boolean value() {
        return this == TRUE;
    }

    @Override
    public Kind kind() {
        return Kind.BOOLEAN;
    }
}
