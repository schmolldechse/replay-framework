package dev.voldechse.replayframework.api.metadata;

/**
 * What made a metadata revision.
 */
public enum MetadataRevisionOperation {
    /**
     * The recording: its title and description and what it wrote itself, such
     * as its markers. Always and only revision zero.
     *
     * @since 1.0
     */
    RECORDED,
    /** One or more values or fixed fields were set. */
    SET,
    /** One or more custom values were removed. */
    REMOVE,
    /** The complete metadata snapshot was replaced. */
    REPLACE
}
