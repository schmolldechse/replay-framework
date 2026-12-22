package dev.voldechse.replayframework.core.playback.timeline;

import dev.voldechse.replayframework.adapter.playback.PlaybackBridge;
import dev.voldechse.replayframework.api.playback.PlaybackBufferOptions;
import dev.voldechse.replayframework.core.async.Owner;
import dev.voldechse.replayframework.core.playback.metrics.PlaybackObserver;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import java.time.Duration;
import java.util.List;
import java.util.function.LongSupplier;

/** Timelines for tests: they run on the test's thread and by the test's clock. */
public final class TestTimelines {

    public static final Duration DURATION = Duration.ofSeconds(20L);
    public static final PlaybackBufferOptions OPTIONS = PlaybackBufferOptions.builder()
            .minimumResumeBuffer(Duration.ofSeconds(1L))
            .maximumOutboundDelay(Duration.ofSeconds(1L))
            .build();

    /** Hears of nothing. */
    public static final PlaybackTimeline.Listener SILENT = new PlaybackTimeline.Listener() {
    };

    private TestTimelines() {
    }

    public static PlaybackTimeline timeline(
            PlaybackData data, PlaybackBridge viewer, Owner owner, LongSupplier now, PlaybackTimeline.Listener listener) {
        return new PlaybackTimeline(
                DURATION, BarrierTimeline.ofTimes(List.of(0L)), data, viewer, () -> {
                }, OPTIONS, owner, Runnable::run, now, listener, PlaybackObserver.NONE);
    }

    static RawPacketFrame frame(long elapsedNanos, long serverTick, int sequence) {
        return new RawPacketFrame(
                elapsedNanos, serverTick, sequence, 1, PacketPayload.copyOf(new byte[] {(byte) sequence}));
    }
}
