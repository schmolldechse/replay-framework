package dev.voldechse.replayframework.core.playback.timeline;

import dev.voldechse.replayframework.adapter.playback.StubPlaybackBridge;
import dev.voldechse.replayframework.adapter.playback.viewer.OutboundBacklog;
import dev.voldechse.replayframework.adapter.playback.viewer.PlaybackEmissionMode;
import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import dev.voldechse.replayframework.format.RawPacketFrame;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/** A viewer that writes down what it is shown and takes it when the test says so. */
public class TestViewer extends StubPlaybackBridge {

    /** The frames shown and {@code "reset"} for every rebuild, in order. */
    final List<Object> shown = new ArrayList<>();
    final List<PlaybackEmissionMode> modes = new ArrayList<>();
    final List<String> simulations = new ArrayList<>();
    final List<CompletableFuture<Void>> deliveries = new ArrayList<>();
    OutboundBacklog backlog = OutboundBacklog.EMPTY;
    /** Whether what is sent waits until the test delivers it. */
    boolean slow;
    int discards;
    public int closes;

    @Override
    protected void deliver(List<RawPacketFrame> frames, PlaybackEmissionMode mode) {
        if (!frames.isEmpty()) {
            modes.add(mode);
            shown.addAll(frames);
        }
    }

    @Override
    protected void resetView() {
        shown.add("reset");
    }

    @Override
    public void simulate(boolean running, PlaybackSpeed speed) {
        simulations.add(running + "@" + speed);
    }

    @Override
    public OutboundBacklog outboundBacklog() {
        return backlog;
    }

    @Override
    public CompletionStage<Void> awaitOutboundIdle() {
        if (!slow) {
            return CompletableFuture.completedFuture(null);
        }
        CompletableFuture<Void> delivery = new CompletableFuture<>();
        deliveries.add(delivery);
        return delivery;
    }

    @Override
    public void discardQueuedReplayPackets() {
        discards++;
        List<CompletableFuture<Void>> dropped = List.copyOf(deliveries);
        deliveries.clear();
        dropped.forEach(delivery -> delivery.completeExceptionally(new CancellationException("discarded")));
    }

    /** The viewer takes everything that was sent. */
    void take() {
        List<CompletableFuture<Void>> taken = List.copyOf(deliveries);
        deliveries.clear();
        taken.forEach(delivery -> delivery.complete(null));
    }

    @Override
    public void close() {
        closes++;
    }

    List<RawPacketFrame> frames() {
        return shown.stream().filter(RawPacketFrame.class::isInstance).map(RawPacketFrame.class::cast).toList();
    }

    long rebuilds() {
        return shown.stream().filter("reset"::equals).count();
    }
}
