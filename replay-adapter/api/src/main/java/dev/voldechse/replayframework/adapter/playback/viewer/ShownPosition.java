package dev.voldechse.replayframework.adapter.playback.viewer;

import java.util.Objects;

/**
 * How far a viewer was served: every frame up to {@code positionNanos} was
 * handed over, and {@code cursor} is the last frame that was. The scene the
 * viewer shows and its position change together.
 *
 * @param positionNanos replay time up to which every frame was handed over
 * @param cursor the last frame handed over
 */
public record ShownPosition(long positionNanos, FrameCursor cursor) {

    /** Nothing was shown yet. */
    public static final ShownPosition START = new ShownPosition(0L, FrameCursor.START);

    /** Validates the coordinates. */
    public ShownPosition {
        if (positionNanos < 0L) {
            throw new IllegalArgumentException("positionNanos must not be negative");
        }
        Objects.requireNonNull(cursor, "cursor");
    }
}
