package dev.voldechse.replayframework.core.recording.writer;

import dev.voldechse.replayframework.adapter.AdapterDescriptor;
import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.packet.PacketRegistry;
import dev.voldechse.replayframework.api.recording.ReplayBudget;
import dev.voldechse.replayframework.core.diagnostics.ServerProbe;
import dev.voldechse.replayframework.core.recording.track.TrackWriter;
import dev.voldechse.replayframework.format.PacketPhase;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.diagnostics.RecordingDiagnostics;
import dev.voldechse.replayframework.format.diagnostics.RecordingDiagnosticsCodec;
import dev.voldechse.replayframework.format.track.TrackSpec;
import dev.voldechse.replayframework.format.track.type.TrackNames;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Collects the recording diagnostics while the writer writes the frames,
 * and writes {@code diagnostics.json} when the recording is sealed.
 *
 * <p>Owned by the writer thread of one recording. A frame costs a few
 * increments; nothing is allocated per frame. Diagnostics are best effort:
 * a failure to write them never fails the recording.</p>
 */
public final class RecordingDiagnosticsCollector {

    /** Length of one timeline window in recording time. */
    static final long WINDOW_NANOS = Duration.ofSeconds(10).toNanos();

    private static final System.Logger LOGGER = System.getLogger(RecordingDiagnosticsCollector.class.getName());
    private static final int TOP_PACKETS = 10;

    private final Fixed fixed;
    private final ServerProbe probe;
    private final LongSupplier recordingStartNanoTime;
    private final Supplier<RecordingDiagnostics.Health> health;
    private final LongSupplier nanoClock;
    private final List<TrackState> tracks = new ArrayList<>();
    private final List<RecordingDiagnostics.Window> windows = new ArrayList<>();
    private long windowStart;
    private long windowFrames;
    private long windowBytes;
    private long lastElapsedNanos;

    /**
     * Creates a collector for one recording.
     *
     * @param fixed what does not change during the recording
     * @param probe the server probe
     * @param recordingStartNanoTime reads {@link System#nanoTime()} at recording time zero, which the first checkpoint decides
     * @param health reads the health counters when the recording is sealed
     */
    public RecordingDiagnosticsCollector(
            Fixed fixed,
            ServerProbe probe,
            LongSupplier recordingStartNanoTime,
            Supplier<RecordingDiagnostics.Health> health) {
        this(fixed, probe, recordingStartNanoTime, health, System::nanoTime);
    }

    /**
     * Creates a collector with its own clock.
     *
     * @param nanoClock the {@link System#nanoTime()} clock; it ends the
     *         timeline when the recording is sealed
     */
    RecordingDiagnosticsCollector(
            Fixed fixed,
            ServerProbe probe,
            LongSupplier recordingStartNanoTime,
            Supplier<RecordingDiagnostics.Health> health,
            LongSupplier nanoClock) {
        this.nanoClock = Objects.requireNonNull(nanoClock, "nanoClock");
        this.fixed = Objects.requireNonNull(fixed, "fixed");
        this.probe = Objects.requireNonNull(probe, "probe");
        this.recordingStartNanoTime = Objects.requireNonNull(recordingStartNanoTime, "recordingStartNanoTime");
        this.health = Objects.requireNonNull(health, "health");
    }

    /** Records one frame written to a track. */
    void frame(TrackSpec track, RawPacketFrame frame, boolean segmentOpened) {
        long elapsed = frame.elapsedNanos();
        while (elapsed >= windowStart + WINDOW_NANOS) {
            closeWindow(windowStart + WINDOW_NANOS);
        }
        int bytes = frame.payload().length();
        windowFrames++;
        windowBytes += bytes;
        lastElapsedNanos = Math.max(lastElapsedNanos, elapsed);
        state(track).frame(frame, bytes, segmentOpened);
    }

    /**
     * Writes {@code diagnostics.json} into the workspace.
     *
     * @param workspace the recording workspace
     * @param artifacts the sealed artifacts of every track
     * @return the written file, or empty when it could not be written
     */
    Optional<Path> write(Path workspace, List<TrackWriter.TrackArtifacts> artifacts) {
        try {
            // The timeline covers the whole recording, also the quiet time
            // after the last frame: the server load matters most there.
            long end = Math.max(lastElapsedNanos + 1, nanoClock.getAsLong() - recordingStartNanoTime.getAsLong());
            while (end > windowStart + WINDOW_NANOS) {
                closeWindow(windowStart + WINDOW_NANOS);
            }
            closeWindow(Math.max(windowStart + 1, end));
            Path target = workspace.resolve(RecordingDiagnostics.PATH);
            new RecordingDiagnosticsCodec().write(target, build(artifacts));
            return Optional.of(target);
        } catch (IOException | RuntimeException failure) {
            LOGGER.log(System.Logger.Level.WARNING, "recording diagnostics could not be written", failure);
            return Optional.empty();
        }
    }

    RecordingDiagnostics build(List<TrackWriter.TrackArtifacts> artifacts) throws IOException {
        List<RecordingDiagnostics.TrackStatistics> trackStatistics = new ArrayList<>();
        Map<Integer, String> names = TrackNames.of(artifacts.stream().map(TrackWriter.TrackArtifacts::spec).toList());
        for (TrackWriter.TrackArtifacts track : artifacts) {
            TrackState state = track.spec().id().value() < tracks.size()
                    ? tracks.get(track.spec().id().value())
                    : null;
            trackStatistics.add(trackStatistics(track, state, names.get(track.spec().id().value())));
        }
        return new RecordingDiagnostics(
                RecordingDiagnostics.SCHEMA,
                fixed.environment(probe.info()),
                fixed.limits(),
                fixed.packets(),
                trackStatistics,
                health.get(),
                windows);
    }

    private TrackState state(TrackSpec track) {
        int id = track.id().value();
        while (tracks.size() <= id) {
            tracks.add(null);
        }
        TrackState state = tracks.get(id);
        if (state == null) {
            state = new TrackState();
            tracks.set(id, state);
        }
        return state;
    }

    private void closeWindow(long end) {
        ServerProbe.LoadSample load = probe.load(
                recordingStartNanoTime.getAsLong() + windowStart, recordingStartNanoTime.getAsLong() + end);
        long[] ticks = load.tickNanos();
        Arrays.sort(ticks);
        windows.add(new RecordingDiagnostics.Window(
                windowStart, end, windowFrames, windowBytes, ticks.length,
                percentile(ticks, 0.0), percentile(ticks, 0.5), percentile(ticks, 0.95), percentile(ticks, 1.0),
                boxed(load.entities()), boxed(load.chunks()), boxed(load.players())));
        windowStart = end;
        windowFrames = 0L;
        windowBytes = 0L;
    }

    private static RecordingDiagnostics.TrackStatistics trackStatistics(
            TrackWriter.TrackArtifacts track, TrackState state, String name) throws IOException {
        TrackSpec descriptor = track.spec();
        List<RecordingDiagnostics.SegmentStatistics> segments = new ArrayList<>();
        List<SegmentState> segmentStates = state == null ? List.of() : state.segments;
        for (int ordinal = 0; ordinal < segmentStates.size(); ordinal++) {
            SegmentState segment = segmentStates.get(ordinal);
            long stored = ordinal < track.segmentFiles().size()
                    ? Files.size(track.segmentFiles().get(ordinal))
                    : 0L;
            segments.add(new RecordingDiagnostics.SegmentStatistics(
                    ordinal, segment.start, segment.end, segment.frames, segment.bytes, stored,
                    segment.ticks.count, segment.ticks.peak));
        }
        return new RecordingDiagnostics.TrackStatistics(
                descriptor.id().value(),
                descriptor.type().id(),
                name,
                state == null ? 0L : state.frames,
                state == null ? 0L : state.bytes,
                state == null ? 0 : state.ticks.peak,
                track.checkpointFiles().size(),
                segments,
                state == null ? List.of() : state.topPackets());
    }

    private static Double percentile(long[] sorted, double fraction) {
        if (sorted.length == 0) {
            return null;
        }
        int index = (int) Math.ceil(fraction * (sorted.length - 1));
        return sorted[index] / 1_000_000.0;
    }

    private static Integer boxed(OptionalInt value) {
        return value.isPresent() ? value.getAsInt() : null;
    }

    private static Long nanos(Optional<Duration> duration) {
        return duration.map(RecordingDiagnosticsCollector::saturatedNanos).orElse(null);
    }

    private static long saturatedNanos(Duration duration) {
        try {
            return duration.toNanos();
        } catch (ArithmeticException overflow) {
            return Long.MAX_VALUE;
        }
    }

    private static Long boxed(OptionalLong value) {
        return value.isPresent() ? value.getAsLong() : null;
    }

    /**
     * What does not change during a recording.
     *
     * @param adapter the adapter's identity
     * @param packets the clientbound play packets of its registry
     * @param limits the limits in effect
     */
    public record Fixed(
            AdapterDescriptor adapter,
            List<RecordingDiagnostics.PacketType> packets,
            RecordingDiagnostics.Limits limits) {

        public Fixed {
            Objects.requireNonNull(adapter, "adapter");
            packets = List.copyOf(packets);
            Objects.requireNonNull(limits, "limits");
        }

        public static Fixed of(AdapterDescriptor adapter, PacketRegistry registry, ReplayBudget budget,
                Duration checkpointInterval) {
            List<RecordingDiagnostics.PacketType> packets = registry.descriptors().stream()
                    .filter(packet -> packet.phase() == PacketPhase.PLAY
                            && packet.direction() == PacketDescriptor.Direction.CLIENTBOUND)
                    .sorted(Comparator.comparingInt(PacketDescriptor::packetId))
                    .map(packet -> new RecordingDiagnostics.PacketType(
                            packet.packetId(),
                            packet.typeName(),
                            packet.disposition().name(),
                            packet.capturedFromTraffic()))
                    .toList();
            RecordingDiagnostics.Limits limits = new RecordingDiagnostics.Limits(
                    budget.maxSegmentBytes(),
                    nanos(budget.maxSegmentDuration()),
                    nanos(budget.maxDuration()),
                    boxed(budget.maxTotalBytes()),
                    boxed(budget.maxPackets()),
                    boxed(budget.maxSegments()),
                    boxed(budget.maxQueueBytes()),
                    saturatedNanos(checkpointInterval));
            return new Fixed(adapter, packets, limits);
        }

        RecordingDiagnostics.Environment environment(ServerProbe.ServerInfo server) {
            return new RecordingDiagnostics.Environment(
                    server.framework(),
                    adapter.adapterId(),
                    adapter.protocolVersion(),
                    adapter.registryFingerprint(),
                    adapter.payloadVersion(),
                    server.minecraftVersion(),
                    server.server(),
                    System.getProperty("java.vendor", "unknown") + " "
                            + System.getProperty("java.version", "unknown"),
                    System.getProperty("os.name", "unknown") + " "
                            + System.getProperty("os.arch", "unknown"));
        }
    }

    /** Frames per server tick: how many ticks had frames, and the most in one. */
    private static final class TickCounter {
        private long lastTick = Long.MIN_VALUE;
        private int inTick;
        private long count;
        private int peak;

        void frame(long tick) {
            if (tick != lastTick) {
                lastTick = tick;
                inTick = 0;
                count++;
            }
            inTick++;
            peak = Math.max(peak, inTick);
        }
    }

    private static final class SegmentState {
        private final long start;
        private long end;
        private long frames;
        private long bytes;
        private final TickCounter ticks = new TickCounter();

        SegmentState(long start) {
            this.start = start;
            this.end = start;
        }
    }

    private static final class TrackState {
        private long frames;
        private long bytes;
        private final TickCounter ticks = new TickCounter();
        private final List<SegmentState> segments = new ArrayList<>();
        private long[] framesById = new long[256];
        private long[] bytesById = new long[256];

        void frame(RawPacketFrame frame, int payloadBytes, boolean segmentOpened) {
            if (segmentOpened || segments.isEmpty()) {
                segments.add(new SegmentState(frame.elapsedNanos()));
            }
            SegmentState segment = segments.getLast();
            segment.end = frame.elapsedNanos();
            segment.frames++;
            segment.bytes += payloadBytes;
            segment.ticks.frame(frame.serverTick());
            frames++;
            bytes += payloadBytes;
            ticks.frame(frame.serverTick());
            int id = frame.packetId();
            if (id >= framesById.length) {
                int length = Math.max(id + 1, framesById.length * 2);
                framesById = Arrays.copyOf(framesById, length);
                bytesById = Arrays.copyOf(bytesById, length);
            }
            framesById[id]++;
            bytesById[id] += payloadBytes;
        }

        List<RecordingDiagnostics.PacketCount> topPackets() {
            List<RecordingDiagnostics.PacketCount> counts = new ArrayList<>();
            for (int id = 0; id < framesById.length; id++) {
                if (framesById[id] > 0L) {
                    counts.add(new RecordingDiagnostics.PacketCount(id, framesById[id], bytesById[id]));
                }
            }
            counts.sort(Comparator.comparingLong(RecordingDiagnostics.PacketCount::frames).reversed()
                    .thenComparingInt(RecordingDiagnostics.PacketCount::packetId));
            return counts.size() > TOP_PACKETS ? counts.subList(0, TOP_PACKETS) : counts;
        }
    }
}
