package dev.voldechse.replayframework.api.document.format;

import dev.voldechse.replayframework.api.document.DocumentException;

/** What happens when an object repeats a key while reading. */
public enum DuplicateKeys {
    /** fail with {@link DocumentException.Kind#SYNTAX} */
    REJECT,
    /** keep the last value, as many parsers do */
    LAST_WINS
}
