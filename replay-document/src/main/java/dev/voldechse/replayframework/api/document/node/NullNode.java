package dev.voldechse.replayframework.api.document.node;

/** The null value. */
public enum NullNode implements Node {
    /** the only instance */
    INSTANCE;

    @Override
    public Kind kind() {
        return Kind.NULL;
    }
}
