package dev.voldechse.replayframework.adapter.paper.argus;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.voldechse.replayframework.adapter.CaptureSubject;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import dev.voldechse.replayframework.api.recording.BlockPosition;
import dev.voldechse.replayframework.api.recording.CuboidRegion;
import dev.voldechse.replayframework.api.recording.RecordingScope;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import net.kyori.adventure.key.Key;
import org.junit.jupiter.api.Test;

class BlockStatesTest {

    private static final UUID OBSERVATION = UUID.randomUUID();
    private static final String WORLD = "minecraft:overworld";
    /** Four chunks: 0..1 on both axes. */
    private static final RecordingScope COVERAGE = RecordingScope.builder()
            .addRegion(new CuboidRegion(Key.key(WORLD),
                    new BlockPosition(0, 0, 0), new BlockPosition(31, 15, 31)))
            .build();
    /** Chunks far from the first coverage. */
    private static final RecordingScope OTHER_COVERAGE = RecordingScope.builder()
            .addRegion(new CuboidRegion(Key.key(WORLD),
                    new BlockPosition(160, 0, 160), new BlockPosition(175, 15, 175)))
            .build();
    private static final BlockPosition CHEST = new BlockPosition(1, 64, 1);
    private static final BlockPosition BARREL = new BlockPosition(2, 64, 1);

    private static final Map<String, Set<BlockPosition>> NONE = Map.of();

    private final List<String> published = new ArrayList<>();
    private final Map<String, List<BlockSample>> chunks = new HashMap<>();
    private final List<String> reads = new ArrayList<>();
    private final List<BlockPosition> lookups = new ArrayList<>();

    @Test
    void readsAChunkCompletelyOnceAndAfterThatOnlyWhatTheServerChanged() {
        BlockStates states = new BlockStates(services(), OBSERVATION);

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
        BlockStates states = new BlockStates(services(), OBSERVATION);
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
        BlockStates states = new BlockStates(services(), OBSERVATION);
        chunks.put("0,0", List.of(block(CHEST, "a")));
        states.tick(COVERAGE, NONE);

        states.tick(COVERAGE, changed(CHEST));

        assertEquals(List.of("1,64,1=a"), published);
    }

    @Test
    void ignoresAChangeOutsideTheChunksItFollows() {
        BlockStates states = new BlockStates(services(), OBSERVATION);
        chunks.put("0,0", List.of(block(CHEST, "a")));
        states.tick(COVERAGE, NONE);

        states.tick(COVERAGE, changed(new BlockPosition(5000, 64, 5000)));

        assertEquals(List.of(BARREL.x() - 1 + "," + 64 + "," + 1 + "=a"), published);
        assertEquals(List.of(), lookups);
    }

    @Test
    void waitsForAChunkThatIsNotLoadedYetAndReadsItWhenItLoads() {
        BlockStates states = new BlockStates(services(), OBSERVATION);

        states.tick(COVERAGE, NONE);
        chunks.put("0,0", List.of(block(CHEST, "a")));
        states.tick(COVERAGE, NONE);

        assertEquals(List.of("1,64,1=a"), published);
    }

    @Test
    void removesTheBlocksOfAChunkThatUnloadsAndPublishesThemAgainWhenItReturns() {
        BlockStates states = new BlockStates(services(), OBSERVATION);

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
        BlockStates states = new BlockStates(services(), OBSERVATION);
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

    private ArgusServices services() {
        ArgusPublisher publisher = new ArgusPublisher() {
            @Override
            public void publish(UUID observationId, UUID sceneId, String world, Object packet) {
            }

            @Override
            public void publishGlobal(UUID observationId, Object packet) {
            }

            @Override
            public void publishState(UUID observationId, CaptureSubject subject, Object packet) {
            }

            @Override
            public void publishPresence(UUID observationId, CaptureSubject subject, boolean present) {
            }

            @Override
            public void publishBlockState(UUID observationId, String world, Object packet) {
                assertEquals(OBSERVATION, observationId);
                assertEquals(WORLD, world);
                published.add((String) packet);
            }

            @Override
            public void sceneClosed(UUID sceneId) {
            }
        };
        ArgusPlatform platform = new ArgusPlatform() {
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
            public Object removeEntities(int[] entityIds) {
                throw new UnsupportedOperationException();
            }

            @Override
            public int trackingRangeBlocks(String world) {
                return 48;
            }

            @Override
            public List<WatchValue<?>> serverValues(
                java.util.function.Supplier<dev.voldechse.replayframework.api.recording.RecordingScope> coverage,
                dev.voldechse.replayframework.api.recording.ScoreboardSource scoreboard) {
                return List.of();
            }

            @Override
            public List<WatchValue<?>> worldValues(
                    String world, java.util.function.Supplier<dev.voldechse.replayframework.api.recording.RecordingScope> coverage) {
                return List.of();
            }

            @Override
            public List<PlayerAnchor> players() {
                return List.of();
            }

            @Override
            public List<SubjectSample> subjects(
                    String world, Collection<CuboidRegion> areas, java.util.function.Predicate<Object> changed) {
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
        return new ArgusServices(platform, publisher, () -> 0L, failure -> {
            throw new AssertionError(failure);
        }, () -> false);
    }
}
