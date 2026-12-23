package dev.voldechse.replayframework.core.inspect;

import dev.voldechse.replayframework.adapter.inspect.PacketInspector;
import dev.voldechse.replayframework.api.diagnostics.inspect.InspectionOverview;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketDetail;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketField;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketInspection;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketPage;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketQuery;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketRef;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketSummary;
import dev.voldechse.replayframework.core.async.Background;
import dev.voldechse.replayframework.core.reading.StoredReplay;
import dev.voldechse.replayframework.core.reading.cache.SegmentCache;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.track.TrackSpec;
import dev.voldechse.replayframework.format.track.TrackType;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Consumer;

/**
 * One open replay. Queries run one after another, each holding the turn, so
 * the caches below are only ever touched by one of them.
 */
final class DefaultPacketInspection implements PacketInspection {

    /** Most segments one page reads; a rare packet type takes several pages. */
    static final int SEGMENTS_PER_PAGE = 4;
    /** Decoded segments kept in memory. */
    private static final int KEPT_SEGMENTS = 2;

    private final StoredReplay replay;
    private final InspectionOverview overview;
    private final Map<Integer, String> names;
    private final Map<Integer, String> dispositions;
    private final Optional<PacketInspector> inspector;
    private final Executor executor;
    private final Consumer<DefaultPacketInspection> released;

    private final Map<SegmentKey, List<RawPacketFrame>> segments =
            new LinkedHashMap<>(4, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<SegmentKey, List<RawPacketFrame>> eldest) {
                    return size() > KEPT_SEGMENTS;
                }
            };
    private final ReentrantLock turn = new ReentrantLock(true);
    private final AtomicBoolean closed = new AtomicBoolean();

    DefaultPacketInspection(
            StoredReplay replay,
            InspectionOverview overview,
            Map<Integer, String> names,
            Map<Integer, String> dispositions,
            Optional<PacketInspector> inspector,
            Executor executor,
            Consumer<DefaultPacketInspection> released) {
        this.replay = Objects.requireNonNull(replay, "replay");
        this.overview = Objects.requireNonNull(overview, "overview");
        this.names = Map.copyOf(names);
        this.dispositions = Map.copyOf(dispositions);
        this.inspector = Objects.requireNonNull(inspector, "inspector");
        this.executor = Objects.requireNonNull(executor, "executor");
        this.released = Objects.requireNonNull(released, "released");
    }

    @Override
    public InspectionOverview overview() {
        return overview;
    }

    @Override
    public CompletionStage<PacketPage> packets(PacketQuery query) {
        Objects.requireNonNull(query, "query");
        return inTurn(() -> {
            TrackSpec track = track(query.track());
            List<SegmentCache.SegmentRef> segments = replay.track(track).segments();
            if (query.resumeAt().isPresent()) {
                PacketRef resume = query.resumeAt().get();
                return scan(query, track, segments, position(segments, resume.segment()), resume.frame());
            }
            int first = 0;
            while (first < segments.size() && segments.get(first).endNanos() < query.fromNanos()) {
                first++;
            }
            return scan(query, track, segments, first, 0);
        });
    }

    @Override
    public CompletionStage<PacketDetail> packet(PacketRef ref) {
        Objects.requireNonNull(ref, "ref");
        return inTurn(() -> {
            TrackSpec track = track(ref.track());
            List<SegmentCache.SegmentRef> refs = replay.track(track).segments();
            List<RawPacketFrame> frames = frames(track, refs.get(position(refs, ref.segment())));
            if (ref.frame() >= frames.size()) {
                throw new IllegalArgumentException("the segment has no frame " + ref.frame());
            }
            return detail(ref, track, frames.get(ref.frame()));
        });
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        // A running query still uses the segments.
        executor.execute(() -> {
            turn.lock();
            try {
                segments.clear();
            } finally {
                turn.unlock();
            }
        });
        released.accept(this);
    }

    private <T> CompletionStage<T> inTurn(Callable<T> query) {
        return Background.supply(executor, replay.id(), () -> {
            turn.lock();
            try {
                if (closed.get()) {
                    throw new IllegalStateException("the inspection is closed");
                }
                return query.call();
            } finally {
                turn.unlock();
            }
        });
    }

    /** One page, from a frame of a segment on. */
    private PacketPage scan(
            PacketQuery query,
            TrackSpec track,
            List<SegmentCache.SegmentRef> refs,
            int firstSegment,
            int firstFrame) throws IOException {
        List<PacketSummary> found = new ArrayList<>();
        for (int index = firstSegment;
                index < refs.size() && refs.get(index).startNanos() < query.toNanos();
                index++) {
            SegmentCache.SegmentRef segment = refs.get(index);
            int from = index == firstSegment ? firstFrame : 0;
            if (index - firstSegment == SEGMENTS_PER_PAGE) {
                return new PacketPage(
                        found, Optional.of(new PacketRef(track.id().value(), segment.ordinal(), from)));
            }
            List<RawPacketFrame> frames = frames(track, segment);
            for (int position = from; position < frames.size(); position++) {
                RawPacketFrame frame = frames.get(position);
                if (frame.elapsedNanos() >= query.toNanos()) {
                    return new PacketPage(found, Optional.empty());
                }
                if (frame.elapsedNanos() < query.fromNanos()
                        || !query.packetIds().isEmpty() && !query.packetIds().contains(frame.packetId())) {
                    continue;
                }
                PacketRef ref = new PacketRef(track.id().value(), segment.ordinal(), position);
                if (found.size() == query.limit()) {
                    return new PacketPage(found, Optional.of(ref));
                }
                found.add(summary(ref, track, frame));
            }
        }
        return new PacketPage(found, Optional.empty());
    }

    private PacketSummary summary(PacketRef ref, TrackSpec track, RawPacketFrame frame) {
        boolean packet = holdsPackets(track);
        return new PacketSummary(
                ref,
                frame.elapsedNanos(),
                frame.serverTick(),
                frame.sequence(),
                frame.packetId(),
                packet ? names.getOrDefault(frame.packetId(), "#" + frame.packetId()) : "#" + frame.packetId(),
                packet ? Optional.ofNullable(dispositions.get(frame.packetId())) : Optional.empty(),
                frame.payload().length());
    }

    /** Whether the packet IDs of a track are those of the adapter's protocol. */
    private static boolean holdsPackets(TrackSpec track) {
        return track.type().content() != TrackType.Content.OWN;
    }

    private PacketDetail detail(PacketRef ref, TrackSpec track, RawPacketFrame frame) {
        byte[] payload = frame.payload().toByteArray();
        if (payload.length > PacketDetail.MAX_PAYLOAD) {
            payload = Arrays.copyOf(payload, PacketDetail.MAX_PAYLOAD);
        }
        Optional<PacketField> fields = Optional.empty();
        Optional<String> undecoded = overview.decodingUnavailable();
        if (!holdsPackets(track)) {
            undecoded = Optional.of("the frames of a " + track.type() + " track are no packets");
        } else if (inspector.isPresent()) {
            try {
                fields = Optional.of(inspector.get().describe(frame));
            } catch (RuntimeException | LinkageError failure) {
                undecoded = Optional.of("the packet could not be decoded: "
                        + Objects.requireNonNullElse(failure.getMessage(), failure.getClass().getSimpleName()));
            }
        }
        return new PacketDetail(summary(ref, track, frame), track.recordedWorld(), payload, fields, undecoded);
    }

    private TrackSpec track(int id) {
        return replay.manifest().track(id)
                .orElseThrow(() -> new IllegalArgumentException("the replay has no track " + id));
    }

    private static int position(List<SegmentCache.SegmentRef> refs, int ordinal) {
        for (int index = 0; index < refs.size(); index++) {
            if (refs.get(index).ordinal() == ordinal) {
                return index;
            }
        }
        throw new IllegalArgumentException("the track has no segment " + ordinal);
    }

    /** The decoded frames of a segment; pages next to each other need the same one. */
    private List<RawPacketFrame> frames(TrackSpec track, SegmentCache.SegmentRef segment) throws IOException {
        SegmentKey key = new SegmentKey(track.id().value(), segment.ordinal());
        List<RawPacketFrame> known = segments.get(key);
        if (known == null) {
            known = replay.track(track).read(segment).frames().all();
            segments.put(key, known);
        }
        return known;
    }

    private record SegmentKey(int track, int segment) {
    }
}
