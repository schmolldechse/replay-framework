package dev.voldechse.replayframework.api.query;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;

/**
 * Immutable page of query results with an opaque continuation cursor.
 *
 * @param <T> result element type
 */
public final class ReplayPage<T> {
    private final List<T> items;
    private final Optional<String> nextCursor;
    private final OptionalLong totalCount;

    /**
     * Creates a result page.
     *
     * @param items result items
     * @param nextCursor opaque cursor for the next page, if present
     */
    public ReplayPage(List<T> items, Optional<String> nextCursor) {
        this(items, nextCursor, OptionalLong.empty());
    }

    /**
     * Creates a page that knows how many replays match.
     *
     * @param items replays of this page
     * @param nextCursor cursor of the following page, if any
     * @param totalCount number of matches across all pages, if counted
     */
    public ReplayPage(List<T> items, Optional<String> nextCursor, OptionalLong totalCount) {
        this.totalCount = Objects.requireNonNull(totalCount, "totalCount");
        this.items = List.copyOf(Objects.requireNonNull(items, "items"));
        this.nextCursor = Objects.requireNonNull(nextCursor, "nextCursor");
        if (this.nextCursor.isPresent() && this.nextCursor.get().isBlank()) {
            throw new IllegalArgumentException("nextCursor must not be blank");
        }
    }

    /**
     * Returns immutable result items.
     *
     * @return result items
     */
    public List<T> items() {
        return items;
    }

    /**
     * Returns the opaque continuation cursor.
     *
     * @return next cursor, or empty when this is the last page
     */
    public Optional<String> nextCursor() {
        return nextCursor;
    }

    /**
     * Returns the number of matching replays across all pages.
     *
     * @return the count, empty unless the query asked for it
     */
    public OptionalLong totalCount() {
        return totalCount;
    }

    /**
     * Returns whether another page follows.
     *
     * @return whether there is a next cursor
     */
    public boolean hasNext() {
        return nextCursor.isPresent();
    }
}
