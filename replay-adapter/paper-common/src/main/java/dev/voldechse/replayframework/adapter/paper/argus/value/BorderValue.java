package dev.voldechse.replayframework.adapter.paper.argus.value;

import java.util.List;

/**
 * The world border. A client moves a resizing border by itself, so it is
 * written when the border does something else than going on: it was moved or
 * set, or its warning changed.
 *
 * @param <P> the version's packet that sets a client's whole border
 */
public abstract class BorderValue<P> implements WatchValue<BorderValue.Reading<P>> {

    /**
     * @param gameTime the game time of the reading
     * @param targetSize the size the border has or moves to
     * @param remainingTicks ticks until it reaches that size; zero when it stands
     * @param packet sets a client to exactly this reading
     */
    public record Reading<P>(
            long gameTime,
            double centerX,
            double centerZ,
            double targetSize,
            long remainingTicks,
            int absoluteMaxSize,
            int warningBlocks,
            int warningTime,
            P packet) {
    }

    @Override
    public final String key() {
        return "world-border";
    }

    @Override
    public final List<Object> packets(Reading<P> reading) {
        return List.of(reading.packet());
    }

    @Override
    public final boolean changed(Reading<P> sent, Reading<P> current) {
        if (sent.centerX() != current.centerX()
                || sent.centerZ() != current.centerZ()
                || sent.targetSize() != current.targetSize()
                || sent.absoluteMaxSize() != current.absoluteMaxSize()
                || sent.warningBlocks() != current.warningBlocks()
                || sent.warningTime() != current.warningTime()) {
            return true;
        }
        long expected = Math.max(0L, sent.remainingTicks() - (current.gameTime() - sent.gameTime()));
        return Math.abs(current.remainingTicks() - expected) > 1L;
    }
}
