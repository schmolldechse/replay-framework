package dev.voldechse.replayframework.adapter.paper.argus.state;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.voldechse.replayframework.adapter.capture.Coverage;
import dev.voldechse.replayframework.adapter.paper.argus.eye.ArgusEye;
import dev.voldechse.replayframework.adapter.paper.argus.eye.EyeSpec;
import dev.voldechse.replayframework.adapter.paper.argus.eye.PlayerAnchor;
import dev.voldechse.replayframework.adapter.paper.argus.platform.ArgusPlatform;
import dev.voldechse.replayframework.adapter.paper.argus.platform.BlockSample;
import dev.voldechse.replayframework.adapter.paper.argus.platform.SubjectSample;
import dev.voldechse.replayframework.adapter.paper.argus.sink.BlockStateSink;
import dev.voldechse.replayframework.adapter.paper.argus.value.WatchValue;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import dev.voldechse.replayframework.api.recording.BlockPosition;
import dev.voldechse.replayframework.api.recording.ScoreboardSource;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

class BlockStatesTest {

    private static final UUID OBSERVATION = UUID.randomUUID();
    private static final String WORLD = "minecraft:overworld";
    /** Four chunks: 0..1 on both axes. */
    private static final Coverage COVERAGE = new Coverage(List.of(
            new Coverage.Area(WORLD, 0, 0, 31, 31)));
    /** Chunks far from the first coverage. */
    private static final Coverage OTHER_COVERAGE = new Coverage(List.of(
            new Coverage.Area(WORLD, 160, 160, 175, 175)));
    private static final BlockPosition CHEST = new BlockPosition(1, 64, 1);
    private static final BlockPosition BARREL = new BlockPosition(2, 64, 1);

    private static final Map<String, Set<BlockPosition>> NONE = Map.of();

    private final List<String> published = new ArrayList<>();
    private final Map<String, List<BlockSample>> chunks = new HashMap<>();
    private final List<String> reads = new ArrayList<>();
    private final List<BlockPosition> lookups = new ArrayList<>();

    @Test
    void readsAChunkCompletelyOnceAndAfterThatOnlyWhatTheServerChanged() {
        BlockStates states = states();

        chunks.put("0,0", List.of(block(CHEST, "a"), block(BARREL, "x")));
        states.tick(COVERAGE, NONE);
        // Nothing told the recording the barrel changed, so nobody looks at it.
        chunks.put("0,0", List.of(block(CHEST, "a"), block(BARREL, "y")));
        states.tick(COVERAGE, NONE);
        states.tick(COVERAGE, changed(BARREL));
        chunks.put("0,0", List.of(block(BARREL, "y")));
        states.tick(COVERAGE, changed(CHEST));

        assertEquals(List.of("1,64,1=a", "2,64,1=x", "2,64,1=y", "removed 1,64,1"), published);
        assertEquals(List.of(BARREL, CHEST), lookups);
        for (String chunk : List.of("0,0", "0,1", "1,0", "1,1")) {
            assertEquals(1, reads.stream().filter(chunk::equals).count(), chunk);
        }
    }

    @Test
    void aPutAndATakeInOneSecondAreTwoStates() {
        BlockStates states = states();
        chunks.put("0,0", List.of(block(CHEST, "empty")));
        states.tick(COVERAGE, NONE);

        chunks.put("0,0", List.of(block(CHEST, "diamond")));
        states.tick(COVERAGE, changed(CHEST));
        chunks.put("0,0", List.of(block(CHEST, "empty")));
        states.tick(COVERAGE, changed(CHEST));

        assertEquals(List.of("1,64,1=empty", "1,64,1=diamond", "1,64,1=empty"), published);
    }

    @Test
    void doesNotPublishABlockWhoseChangeLeftItAsItWas() {
        BlockStates states = states();
        chunks.put("0,0", List.of(block(CHEST, "a")));
        states.tick(COVERAGE, NONE);

        states.tick(COVERAGE, changed(CHEST));

        assertEquals(List.of("1,64,1=a"), published);
    }

    @Test
    void ignoresAChangeOutsideTheChunksItFollows() {
        BlockStates states = states();
        chunks.put("0,0", List.of(block(CHEST, "a")));
        states.tick(COVERAGE, NONE);

        states.tick(COVERAGE, changed(new BlockPosition(5000, 64, 5000)));

        assertEquals(List.of(BARREL.x() - 1 + "," + 64 + "," + 1 + "=a"), published);
        assertEquals(List.of(), lookups);
    }

    @Test
    void waitsForAChunkThatIsNotLoadedYetAndReadsItWhenItLoads() {
        BlockStates states = states();

        states.tick(COVERAGE, NONE);
        chunks.put("0,0", List.of(block(CHEST, "a")));
        states.tick(COVERAGE, NONE);

        assertEquals(List.of("1,64,1=a"), published);
    }

    @Test
    void removesTheBlocksOfAChunkThatUnloadsAndPublishesThemAgainWhenItReturns() {
        BlockStates states = states();

        chunks.put("0,0", List.of(block(CHEST, "a")));
        states.tick(COVERAGE, NONE);
        chunks.remove("0,0");
        states.tick(COVERAGE, NONE);
        chunks.put("0,0", List.of(block(CHEST, "a")));
        states.tick(COVERAGE, NONE);

        assertEquals(List.of("1,64,1=a", "removed 1,64,1", "1,64,1=a"), published);
    }

    @Test
    void removesTheBlocksOfAChunkThatLeavesTheCoverage() {
        BlockStates states = states();
        chunks.put("0,0", List.of(block(CHEST, "a")));
        states.tick(COVERAGE, NONE);

        states.tick(OTHER_COVERAGE, NONE);

        assertEquals(List.of("1,64,1=a", "removed 1,64,1"), published);
    }

    @Test
    void coversEveryChunkTheRegionsTouch() {
        assertEquals(4, BlockStates.chunks(COVERAGE).size());
    }

    private static Map<String, Set<BlockPosition>> changed(BlockPosition position) {
        return Map.of(WORLD, Set.of(position));
    }

    private static String chunkOf(BlockPosition position) {
        return (position.x() >> 4) + "," + (position.z() >> 4);
    }

    private static BlockSample block(BlockPosition position, String state) {
        return new BlockSample(position, state.hashCode(),
                () -> position.x() + "," + position.y() + "," + position.z() + "=" + state);
    }

    private BlockStates states() {
        BlockStateSink sink = new BlockStateSink() {
            @Override
            public void publish(UUID observationId, String world, Object packet) {
                assertEquals(OBSERVATION, observationId);
                assertEquals(WORLD, world);
                published.add((String) packet);
            }
        };
        return new BlockStates(platform(), sink, OBSERVATION);
    }

    private ArgusPlatform platform() {

        return new ArgusPlatform() {
            @Override
            public ArgusEye openEye(EyeSpec spec, Consumer<Object> packets) {
                throw new UnsupportedOperationException();
            }

            @Override
            public List<Object> unbundle(Object packet) {
                return List.of(packet);
            }

            @Override
            public Optional<ClientboundPacketDefinition<?>> definition(Object packet) {
                return Optional.empty();
            }

            @Override
            public Object forgetChunk(int chunkX, int chunkZ) {
                throw new UnsupportedOperationException();
            }

            @Override
            public List<Object> effects(String world, int entityId) {
                throw new UnsupportedOperationException();
            }

            @Override
            public Object removeEntities(int[] entityIds) {
                throw new UnsupportedOperationException();
            }

            @Override
            public int trackingRangeBlocks(String world) {
                return 48;
            }

            @Override
            public List<WatchValue<?>> serverValues(
                java.util.function.Supplier<Coverage> coverage,
                ScoreboardSource scoreboard) {
                return List.of();
            }

            @Override
            public List<WatchValue<?>> worldValues(
                    String world, java.util.function.Supplier<Coverage> coverage) {
                return List.of();
            }

            @Override
            public List<PlayerAnchor> players() {
                return List.of();
            }

            @Override
            public List<SubjectSample> subjects(
                    String world, Collection<Coverage.Area> areas, java.util.function.Predicate<Object> changed) {
                return List.of();
            }

            @Override
            public Optional<BlockSample> blockState(String world, BlockPosition position) {
                lookups.add(position);
                return chunks.getOrDefault(chunkOf(position), List.of()).stream()
                        .filter(sample -> sample.position().equals(position))
                        .findFirst();
            }

            @Override
            public boolean chunkLoaded(String world, int chunkX, int chunkZ) {
                String key = chunkX + "," + chunkZ;
                return !key.equals("0,0") || chunks.containsKey(key);
            }

            @Override
            public Optional<List<BlockSample>> blockStates(String world, int chunkX, int chunkZ) {
                String key = chunkX + "," + chunkZ;
                reads.add(key);
                // Chunk 0,0 is unloaded unless a test put blocks in it.
                if (key.equals("0,0")) {
                    return Optional.ofNullable(chunks.get(key));
                }
                return Optional.of(List.of());
            }

            @Override
            public Object blockStateRemoved(BlockPosition position) {
                return "removed " + position.x() + "," + position.y() + "," + position.z();
            }
        };
    }
}
