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
import java.util.stream.Collectors;

/**
 * The blocks of one watch with state the scene does not show, such as the
 * contents of chests, inside what the watch's eyes cover.
 *
 * <p>Every chunk of the coverage is read once per sampling interval. The
 * chunks are spread over the ticks of the interval by a fixed hash, so a
 * large storage hall costs a little every tick instead of a lot at once. A
 * block that is new to the recording, or whose signature changed, gets its
 * complete state published; a block that is gone from a chunk gets a removal.
 * A chunk that leaves the coverage or unloads gets a removal for each of its
 * known blocks, so the recording does not keep their contents past the time
 * they were watched; it is read completely again when it returns.</p>
 *
 * <p>Runs on the server thread.</p>
 */
final class BlockStates {

    private final ArgusServices services;
    private final UUID observationId;
    private final long intervalTicks;
    private final Map<Chunk, Map<BlockPosition, Long>> known = new HashMap<>();
    private long tick;
    private List<ChunkArea> areas = List.of();
    /** The covered chunks, by the tick of the sampling interval that reads them. */
    private Map<Long, List<Chunk>> turns = Map.of();

    BlockStates(ArgusServices services, UUID observationId, long intervalTicks) {
        this.services = Objects.requireNonNull(services, "services");
        this.observationId = Objects.requireNonNull(observationId, "observationId");
        if (intervalTicks < 1L) {
            throw new IllegalArgumentException("intervalTicks must be positive");
        }
        this.intervalTicks = intervalTicks;
    }

    /** Reads the chunks of the coverage whose turn it is this tick. */
    void tick(RecordingScope coverage) {
        List<ChunkArea> covered = areas(coverage);
        if (!covered.equals(areas)) {
            cover(covered);
        }
        long phase = Math.floorMod(tick++, intervalTicks);
        turns.getOrDefault(phase, List.of()).forEach(this::read);
    }

    /** Rebuilds the reading plan; the coverage is a new object every tick but rarely covers new chunks. */
    private void cover(List<ChunkArea> covered) {
        Set<Chunk> chunks = chunks(covered);
        for (Chunk chunk : List.copyOf(known.keySet())) {
            if (!chunks.contains(chunk)) {
                forget(chunk);
            }
        }
        turns = chunks.stream().collect(Collectors.groupingBy(
                chunk -> Math.floorMod((long) chunk.hashCode(), intervalTicks)));
        areas = covered;
    }

    private void read(Chunk chunk) {
        Optional<List<BlockSample>> samples = services.platform().blockStates(chunk.world(), chunk.x(), chunk.z());
        if (samples.isEmpty()) {
            forget(chunk);
            return;
        }
        Map<BlockPosition, Long> before = known.getOrDefault(chunk, Map.of());
        Map<BlockPosition, Long> now = new HashMap<>();
        for (BlockSample sample : samples.get()) {
            now.put(sample.position(), sample.signature());
            Long previous = before.get(sample.position());
            if (previous == null || previous != sample.signature()) {
                publish(chunk.world(), sample.packet().get());
            }
        }
        for (BlockPosition gone : before.keySet()) {
            if (!now.containsKey(gone)) {
                publish(chunk.world(), services.platform().blockStateRemoved(gone));
            }
        }
        known.put(chunk, now);
    }

    /** Publishes the removal of every block known in a chunk and stops following the chunk. */
    private void forget(Chunk chunk) {
        Map<BlockPosition, Long> blocks = known.remove(chunk);
        if (blocks != null) {
            blocks.keySet().forEach(gone -> publish(chunk.world(), services.platform().blockStateRemoved(gone)));
        }
    }

    private void publish(String world, Object packet) {
        services.publisher().publishBlockState(observationId, world, packet);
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
