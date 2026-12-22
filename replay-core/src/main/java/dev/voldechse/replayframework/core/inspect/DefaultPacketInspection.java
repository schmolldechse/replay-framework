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
import dev.voldechse.replayframework.core.artifact.ReplayArtifactReader;
import dev.voldechse.replayframework.core.playback.TrackSegments;
import dev.voldechse.replayframework.core.playback.cache.SegmentCache;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.index.ReplayIndex;
import dev.voldechse.replayframework.format.index.ReplayIndexReader;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.segment.ReplaySegmentReader;
import dev.voldechse.replayframework.format.track.TrackSpec;
import dev.voldechse.replayframework.format.track.TrackType;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * One open replay. Queries run one after another, so the caches below are
 * only ever touched by one of them.
 */
final class DefaultPacketInspection implements PacketInspection {

    /** Most segments one page reads; a rare packet type takes several pages. */
    static final int SEGMENTS_PER_PAGE = 4;
    /** Decoded segments kept in memory. */
    private static final int KEPT_SEGMENTS = 2;

    private static final System.Logger LOGGER = System.getLogger(DefaultPacketInspection.class.getName());

    private final ReplayArtifactReader.VerifiedReplay replay;
    private final InspectionOverview overview;
    private final Map<Integer, String> names;
    private final Map<Integer, String> dispositions;
    private final Optional<PacketInspector> inspector;
    private final ReplayArtifactReader reader;
    private final ReplayIndexReader indexReader;
    private final ReplaySegmentReader segmentReader;
    private final Path directory;
    private final Executor executor;
    private final Consumer<DefaultPacketInspection> released;

    private final Map<Integer, List<SegmentCache.SegmentRef>> tracks = new HashMap<>();
    private final Map<SegmentKey, List<RawPacketFrame>> segments =
            new LinkedHashMap<>(4, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<SegmentKey, List<RawPacketFrame>> eldest) {
                    return size() > KEPT_SEGMENTS;
                }
            };
    private CompletableFuture<?> tail = CompletableFuture.completedFuture(null);
    private boolean closed;

    DefaultPacketInspection(
            ReplayArtifactReader.VerifiedReplay replay,
            InspectionOverview overview,
            Map<Integer, String> names,
            Map<Integer, String> dispositions,
            Optional<PacketInspector> inspector,
            ReplayArtifactReader reader,
            ReplayIndexReader indexReader,
            ReplaySegmentReader segmentReader,
            Path directory,
            Executor executor,
            Consumer<DefaultPacketInspection> released) {
        this.replay = Objects.requireNonNull(replay, "replay");
        this.overview = Objects.requireNonNull(overview, "overview");
        this.names = Map.copyOf(names);
        this.dispositions = Map.copyOf(dispositions);
        this.inspector = Objects.requireNonNull(inspector, "inspector");
        this.reader = Objects.requireNonNull(reader, "reader");
        this.indexReader = Objects.requireNonNull(indexReader, "indexReader");
        this.segmentReader = Objects.requireNonNull(segmentReader, "segmentReader");
        this.directory = Objects.requireNonNull(directory, "directory");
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
        return enqueue(() -> {
            TrackSpec track = track(query.track());
            return segmentRefs(track).thenCompose(refs -> {
                int first = 0;
                int frame = 0;
                if (query.resumeAt().isPresent()) {
                    PacketRef resume = query.resumeAt().get();
                    first = position(refs, resume.segment());
                    frame = resume.frame();
                } else {
                    while (first < refs.size() && refs.get(first).endNanos() < query.fromNanos()) {
                        first++;
                    }
                }
                return scan(query, track, refs, first, frame, new ArrayList<>(), SEGMENTS_PER_PAGE);
            });
        });
    }

    @Override
    public CompletionStage<PacketDetail> packet(PacketRef ref) {
        Objects.requireNonNull(ref, "ref");
        return enqueue(() -> {
            TrackSpec track = track(ref.track());
            return segmentRefs(track).thenCompose(refs -> {
                SegmentCache.SegmentRef segment = refs.get(position(refs, ref.segment()));
                return frames(track, segment).thenApplyAsync(frames -> {
                    if (ref.frame() >= frames.size()) {
                        throw new IllegalArgumentException("the segment has no frame " + ref.frame());
                    }
                    return detail(ref, track, frames.get(ref.frame()));
                }, executor);
            });
        });
    }

    @Override
    public synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        // A running query still uses the directory.
        tail.whenCompleteAsync((ignored, failure) -> {
            segments.clear();
            delete(directory);
        }, executor);
        released.accept(this);
    }

    private synchronized <T> CompletionStage<T> enqueue(Supplier<CompletionStage<T>> query) {
        if (closed) {
            return CompletableFuture.failedFuture(new IllegalStateException("the inspection is closed"));
        }
        CompletableFuture<T> result = tail
                .handle((ignored, failure) -> null)
                .thenComposeAsync(ignored -> query.get(), executor);
        tail = result;
        return result;
    }

    private CompletionStage<PacketPage> scan(
            PacketQuery query,
            TrackSpec track,
            List<SegmentCache.SegmentRef> refs,
            int index,
            int firstFrame,
            List<PacketSummary> found,
            int segmentsLeft) {
        if (index >= refs.size() || refs.get(index).startNanos() >= query.toNanos()) {
            return CompletableFuture.completedFuture(new PacketPage(found, Optional.empty()));
        }
        SegmentCache.SegmentRef segment = refs.get(index);
        if (segmentsLeft == 0) {
            return CompletableFuture.completedFuture(new PacketPage(
                    found, Optional.of(new PacketRef(track.id().value(), segment.ordinal(), firstFrame))));
        }
        return frames(track, segment).thenComposeAsync(frames -> {
            for (int position = firstFrame; position < frames.size(); position++) {
                RawPacketFrame frame = frames.get(position);
                if (frame.elapsedNanos() < query.fromNanos()) {
                    continue;
                }
                if (frame.elapsedNanos() >= query.toNanos()) {
                    return CompletableFuture.completedFuture(new PacketPage(found, Optional.empty()));
                }
                if (!query.packetIds().isEmpty() && !query.packetIds().contains(frame.packetId())) {
                    continue;
                }
                PacketRef ref = new PacketRef(track.id().value(), segment.ordinal(), position);
                if (found.size() == query.limit()) {
                    return CompletableFuture.completedFuture(new PacketPage(found, Optional.of(ref)));
                }
                found.add(summary(ref, track, frame));
            }
            return scan(query, track, refs, index + 1, 0, found, segmentsLeft - 1);
        }, executor);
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

    private CompletionStage<List<SegmentCache.SegmentRef>> segmentRefs(TrackSpec track) {
        List<SegmentCache.SegmentRef> known = tracks.get(track.id().value());
        if (known != null) {
            return CompletableFuture.completedFuture(known);
        }
        ReplayManifest.ArtifactFile file = replay.manifest().files(track).stream()
                .filter(candidate -> candidate.type() == ReplayManifest.ArtifactType.INDEX)
                .findFirst()
                .orElseThrow();
        Path target = directory.resolve("index-" + track.id().value() + ".bin");
        return reader.fetchVerified(replay, file, target).thenApplyAsync(path -> {
            try {
                ReplayIndex index = indexReader.read(path);
                List<SegmentCache.SegmentRef> refs = TrackSegments.of(replay.manifest(), track, index);
                Files.delete(path);
                tracks.put(track.id().value(), refs);
                return refs;
            } catch (IOException exception) {
                throw new UncheckedIOException("the index of track " + track.id().value() + " cannot be read", exception);
            }
        }, executor);
    }

    /** The frames of a segment; its file is removed as soon as it is decoded. */
    private CompletionStage<List<RawPacketFrame>> frames(TrackSpec track, SegmentCache.SegmentRef segment) {
        SegmentKey key = new SegmentKey(track.id().value(), segment.ordinal());
        List<RawPacketFrame> cached = segments.get(key);
        if (cached != null) {
            return CompletableFuture.completedFuture(cached);
        }
        Path target = directory.resolve("segment-" + track.id().value() + "-" + segment.ordinal());
        return reader.fetchVerified(replay, segment.artifact(), target).thenApplyAsync(path -> {
            try {
                List<RawPacketFrame> frames = segmentReader.read(path, track).frames();
                Files.delete(path);
                segments.put(key, frames);
                return frames;
            } catch (IOException exception) {
                throw new UncheckedIOException("segment " + segment.ordinal() + " cannot be read", exception);
            }
        }, executor);
    }

    private static void delete(Path directory) {
        try {
            Files.walkFileTree(directory, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                    Files.delete(file);
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(Path visited, IOException failure) throws IOException {
                    Files.delete(visited);
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException exception) {
            LOGGER.log(System.Logger.Level.WARNING, "could not delete the inspection workspace " + directory, exception);
        }
    }

    private record SegmentKey(int track, int segment) {
    }
}
