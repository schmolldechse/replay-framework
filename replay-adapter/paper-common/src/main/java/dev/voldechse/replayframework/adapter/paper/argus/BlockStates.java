package dev.voldechse.replayframework.adapter.paper.argus;

import dev.voldechse.replayframework.api.recording.BlockPosition;
import dev.voldechse.replayframework.api.recording.RecordingScope;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * The blocks of one watch with state the scene does not show, such as the
 * contents of chests, inside what the watch's eyes cover.
 *
 * <p>A chunk that is loaded and covered is read completely once; every block
 * with state gets its complete state published. After that a block is read
 * only when the server says it changed, in the tick after, so a change and
 * its reversal within a second are two states. A block whose signature
 * changed gets its complete state published; a block that is gone gets a
 * removal. A chunk that leaves the coverage or unloads gets a removal for
 * each of its known blocks, so the recording does not keep their contents
 * past the time they were watched; it is read completely again when it
 * returns.</p>
 *
 * <p>Runs on the server thread.</p>
 */
final class BlockStates {

    private final ArgusPlatform platform;
    private final BlockStateSink sink;
    private final UUID observationId;
    private final Map<Chunk, Map<BlockPosition, Long>> known = new HashMap<>();
    private List<ChunkArea> areas = List.of();
    private Set<Chunk> covered = Set.of();

    BlockStates(ArgusPlatform platform, BlockStateSink sink, UUID observationId) {
        this.platform = Objects.requireNonNull(platform, "platform");
        this.sink = Objects.requireNonNull(sink, "sink");
        this.observationId = Objects.requireNonNull(observationId, "observationId");
    }

    /**
     * Follows the loading of the coverage's chunks and reads the blocks the
     * server changed.
     *
     * @param changed the blocks the server changed since the last tick, by world
     */
    void tick(RecordingScope coverage, Map<String, Set<BlockPosition>> changed) {
        List<ChunkArea> now = areas(coverage);
        if (!now.equals(areas)) {
            cover(now);
        }
        for (Chunk chunk : covered) {
            if (!known.containsKey(chunk)) {
                read(chunk);
            } else if (!platform.chunkLoaded(chunk.world(), chunk.x(), chunk.z())) {
                forget(chunk);
            }
        }
        changed.forEach((world, positions) -> positions.forEach(position -> {
            Chunk chunk = new Chunk(world, position.x() >> 4, position.z() >> 4);
            if (known.containsKey(chunk)) {
                update(chunk, position);
            }
        }));
    }

    /** Rebuilds the chunks to follow; the coverage is a new object every tick but rarely covers new chunks. */
    private void cover(List<ChunkArea> now) {
        Set<Chunk> chunks = chunks(now);
        for (Chunk chunk : List.copyOf(known.keySet())) {
            if (!chunks.contains(chunk)) {
                forget(chunk);
            }
        }
        covered = chunks;
        areas = now;
    }

    /** Reads a chunk completely, if it is loaded. */
    private void read(Chunk chunk) {
        Optional<List<BlockSample>> samples = platform.blockStates(chunk.world(), chunk.x(), chunk.z());
        if (samples.isEmpty()) {
            return;
        }
        Map<BlockPosition, Long> blocks = new HashMap<>();
        for (BlockSample sample : samples.get()) {
            blocks.put(sample.position(), sample.signature());
            publish(chunk.world(), sample.packet().get());
        }
        known.put(chunk, blocks);
    }

    /** Reads one block of a chunk that is being followed. */
    private void update(Chunk chunk, BlockPosition position) {
        Map<BlockPosition, Long> blocks = known.get(chunk);
        Optional<BlockSample> sample = platform.blockState(chunk.world(), position);
        if (sample.isPresent()) {
            Long previous = blocks.get(position);
            long signature = sample.get().signature();
            if (previous == null || previous != signature) {
                blocks.put(position, signature);
                publish(chunk.world(), sample.get().packet().get());
            }
        } else if (blocks.remove(position) != null) {
            publish(chunk.world(), platform.blockStateRemoved(position));
        }
    }

    /** Publishes the removal of every block known in a chunk and stops following the chunk. */
    private void forget(Chunk chunk) {
        Map<BlockPosition, Long> blocks = known.remove(chunk);
        if (blocks != null) {
            blocks.keySet().forEach(gone -> publish(chunk.world(), platform.blockStateRemoved(gone)));
        }
    }

    private void publish(String world, Object packet) {
        sink.publish(observationId, world, packet);
    }

    /** Every chunk the coverage touches, in a stable order. */
    static Set<Chunk> chunks(RecordingScope coverage) {
        return chunks(areas(coverage));
    }

    private static List<ChunkArea> areas(RecordingScope coverage) {
        return coverage.regions().stream()
                .map(region -> new ChunkArea(
                        region.world().asString(),
                        region.min().x() >> 4,
                        region.max().x() >> 4,
                        region.min().z() >> 4,
                        region.max().z() >> 4))
                .toList();
    }

    private static Set<Chunk> chunks(List<ChunkArea> areas) {
        Set<Chunk> chunks = new LinkedHashSet<>();
        for (ChunkArea area : areas) {
            for (int x = area.minX(); x <= area.maxX(); x++) {
                for (int z = area.minZ(); z <= area.maxZ(); z++) {
                    chunks.add(new Chunk(area.world(), x, z));
                }
            }
        }
        return chunks;
    }

    /** The chunk rectangle of one covered region. */
    private record ChunkArea(String world, int minX, int maxX, int minZ, int maxZ) {
    }

    /** A chunk of a world. */
    record Chunk(String world, int x, int z) {
    }
}
