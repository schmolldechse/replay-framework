package dev.voldechse.replayframework.api.document.format;

/** How a {@link DocumentFormat} lays out a node. */
public enum Style {
    /** no whitespace, keys in order; for the wire and stored formats */
    COMPACT,
    /** indented with line breaks; for files people edit */
    PRETTY,
    /**
     * compact, keys sorted, numbers normalized ({@code 1.50} becomes
     * {@code 1.5}); equal nodes give equal bytes, for hashes and comparisons
     */
    CANONICAL
}
