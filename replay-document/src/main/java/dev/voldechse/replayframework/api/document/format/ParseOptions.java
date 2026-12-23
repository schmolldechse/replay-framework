package dev.voldechse.replayframework.api.document.format;

import dev.voldechse.replayframework.api.document.DocumentException;
import java.util.Objects;

/**
 * Limits and leniency of reading, the same for every {@link DocumentFormat}.
 * Every exceeded limit fails with {@link DocumentException.Kind#LIMIT}.
 *
 * @param duplicateKeys what a repeated key does
 * @param allowTrailingData whether text after the first value is ignored
 * @param maxDepth how deeply objects and arrays may nest
 * @param maxLength how many characters may be read
 */
public record ParseOptions(DuplicateKeys duplicateKeys, boolean allowTrailingData, int maxDepth, long maxLength) {

    /** Rejects duplicates and trailing data; depth 256; no length limit. */
    public static final ParseOptions DEFAULT = new ParseOptions(DuplicateKeys.REJECT, false, 256, Long.MAX_VALUE);

    /** Checks the limits. */
    public ParseOptions {
        Objects.requireNonNull(duplicateKeys, "duplicateKeys");
        if (maxDepth < 1) {
            throw new IllegalArgumentException("maxDepth must be positive");
        }
        if (maxLength < 1) {
            throw new IllegalArgumentException("maxLength must be positive");
        }
    }

    /**
     * {@return a copy}
     *
     * @param value what a repeated key does
     */
    public ParseOptions withDuplicateKeys(DuplicateKeys value) {
        return new ParseOptions(value, allowTrailingData, maxDepth, maxLength);
    }

    /**
     * {@return a copy}
     *
     * @param value whether text after the first value is ignored
     */
    public ParseOptions withTrailingData(boolean value) {
        return new ParseOptions(duplicateKeys, value, maxDepth, maxLength);
    }

    /**
     * {@return a copy}
     *
     * @param value how deeply objects and arrays may nest
     */
    public ParseOptions withMaxDepth(int value) {
        return new ParseOptions(duplicateKeys, allowTrailingData, value, maxLength);
    }

    /**
     * {@return a copy}
     *
     * @param value how many characters may be read, for untrusted input
     */
    public ParseOptions withMaxLength(long value) {
        return new ParseOptions(duplicateKeys, allowTrailingData, maxDepth, value);
    }
}
