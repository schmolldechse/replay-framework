package dev.voldechse.replayframework.core.playback;

import dev.voldechse.replayframework.adapter.playback.BlockStateDecoder;
import dev.voldechse.replayframework.api.playback.SubjectState;
import dev.voldechse.replayframework.api.recording.BlockPosition;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.index.BarrierTimeline;
import dev.voldechse.replayframework.format.index.ReplayIndex;
import dev.voldechse.replayframework.format.index.SeekPoint;
import dev.voldechse.replayframework.format.track.BlockStateTrack;
import dev.voldechse.replayframework.format.track.TrackKey;
import dev.voldechse.replayframework.format.track.TrackSpec;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * The block state tracks of one playback, opened when a container's contents
 * are first asked for and closed with the playback. It knows no subjects or
 * presence; a query names its world and block position.
 */
final class BlockStateTracks implements AutoCloseable {

    private final Map<TrackKey, BlockStateTrack> tracks;
    private final BarrierTimeline barriers;
    private final long durationNanos;
    private final BlockStateDecoder decoder;
    private final Function<TrackSpec, CompletionStage<MergedTrackData.Track>> opener;
    private final Map<Integer, CompletableFuture<MergedTrackData.Track>> open = new ConcurrentHashMap<>();
    private final Map<Integer, CachedCheckpoint> checkpoints = new ConcurrentHashMap<>();
    private final Map<Integer, CachedBlocks> blocks = new ConcurrentHashMap<>();
    private volatile boolean closed;

    /**
     * @param tracks the replay's tracks; only block state tracks are indexed
     * @param reference the index the playback seeks on
     * @param durationNanos the replay duration
     * @param decoder decodes block state frames
     * @param opener opens a track's playback data
     */
    BlockStateTracks(
            List<TrackSpec> tracks,
            ReplayIndex reference,
            long durationNanos,
            BlockStateDecoder decoder,
            Function<TrackSpec, CompletionStage<MergedTrackData.Track>> opener) {
        this(tracks, BarrierTimeline.from(reference), durationNanos, decoder, opener);
    }

    BlockStateTracks(
            List<TrackSpec> tracks,
            BarrierTimeline barriers,
            long durationNanos,
            BlockStateDecoder decoder,
            Function<TrackSpec, CompletionStage<MergedTrackData.Track>> opener) {
        Map<TrackKey, BlockStateTrack> blocksByWorld = new LinkedHashMap<>();
        for (TrackSpec track : tracks) {
            if (track instanceof BlockStateTrack block) {
                blocksByWorld.put(track.key(), block);
            }
        }
        this.tracks = blocksByWorld;
        this.barriers = Objects.requireNonNull(barriers, "barriers");
        this.durationNanos = durationNanos;
        this.decoder = Objects.requireNonNull(decoder, "decoder");
        this.opener = Objects.requireNonNull(opener, "opener");
    }

    /** The contents of a block at a playback position. */
    CompletionStage<Optional<SubjectState>> block(String world, BlockPosition block, Duration position) {
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(block, "block");
        Objects.requireNonNull(position, "position");
        if (closed) {
            return CompletableFuture.failedFuture(new IllegalStateException("playback is closed"));
        }
        BlockStateTrack track = tracks.get(TrackKey.blockState(world));
        if (track == null) {
            return CompletableFuture.completedFuture(Optional.empty());
        }
        int trackId = track.id().value();
        return read(track, position).thenApply(read -> {
            CachedBlocks cached = blocks.compute(trackId, (id, previous) ->
                    previous != null && previous.ordinal() == read.ordinal()
                            && previous.frames() == read.after().size()
                            ? previous
                            : new CachedBlocks(read.ordinal(), read.after().size(), new ConcurrentHashMap<>()));
            return cached.states().computeIfAbsent(block, wanted -> decoder.decodeBlock(wanted, read.all()));
        });
    }

    private CompletionStage<Read> read(BlockStateTrack track, Duration position) {
        BarrierTimeline.Barrier barrier = barriers.seekFloor(position)
                .orElseThrow(() -> new IllegalStateException("replay has no checkpoint before " + position));
        long end = Math.min(position.toNanos() + 1L, durationNanos + 1L);
        int ordinal = barrier.ordinal();
        return open(track).thenCompose(data -> {
            SeekPoint anchor = data.anchor(barrier.ordinal());
            CompletionStage<List<RawPacketFrame>> checkpoint = checkpoint(track.id().value(), ordinal, data, anchor);
            CompletionStage<List<RawPacketFrame>> deltas = data.data().framesAfter(anchor, Duration.ofNanos(end));
            return checkpoint.thenCombine(deltas, (base, after) -> new Read(ordinal, base, after));
        });
    }

    private CompletionStage<List<RawPacketFrame>> checkpoint(
            int trackId, int ordinal, MergedTrackData.Track data, SeekPoint anchor) {
        CachedCheckpoint cached = checkpoints.get(trackId);
        if (cached != null && cached.ordinal() == ordinal && !cached.frames().isCompletedExceptionally()) {
            return cached.frames();
        }
        CompletableFuture<List<RawPacketFrame>> frames =
                data.data().checkpointFrames(anchor).toCompletableFuture();
        checkpoints.put(trackId, new CachedCheckpoint(ordinal, frames));
        return frames;
    }

    private record Read(int ordinal, List<RawPacketFrame> checkpoint, List<RawPacketFrame> after) {
        List<RawPacketFrame> all() {
            List<RawPacketFrame> frames = new ArrayList<>(checkpoint.size() + after.size());
            frames.addAll(checkpoint);
            frames.addAll(after);
            return frames;
        }
    }

    private record CachedCheckpoint(int ordinal, CompletableFuture<List<RawPacketFrame>> frames) {
    }

    private record CachedBlocks(int ordinal, int frames, Map<BlockPosition, Optional<SubjectState>> states) {
    }

    @Override
    public void close() {
        closed = true;
        open.values().forEach(track -> track.thenAccept(opened -> opened.data().close()));
        open.clear();
        checkpoints.clear();
        blocks.clear();
    }

    private CompletableFuture<MergedTrackData.Track> open(BlockStateTrack track) {
        return open.computeIfAbsent(track.id().value(), ignored -> {
            CompletableFuture<MergedTrackData.Track> opening = opener.apply(track).toCompletableFuture();
            opening.whenComplete((opened, failure) -> {
                if (failure != null) {
                    open.remove(track.id().value(), opening);
                }
            });
            return opening;
        });
    }
}
