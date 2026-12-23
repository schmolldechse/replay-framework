package dev.voldechse.replayframework.adapter.paper.argus.scene;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.voldechse.replayframework.adapter.capture.Coverage;
import dev.voldechse.replayframework.adapter.paper.argus.eye.ArgusEye;
import dev.voldechse.replayframework.adapter.paper.argus.eye.EyeSpec;
import dev.voldechse.replayframework.adapter.paper.argus.eye.PlayerAnchor;
import dev.voldechse.replayframework.adapter.paper.argus.platform.ArgusPlatform;
import dev.voldechse.replayframework.adapter.paper.argus.platform.BlockSample;
import dev.voldechse.replayframework.adapter.paper.argus.platform.SubjectSample;
import dev.voldechse.replayframework.adapter.paper.argus.value.WatchValue;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import dev.voldechse.replayframework.api.recording.BlockPosition;
import dev.voldechse.replayframework.api.recording.ScoreboardSource;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

class GlobalValuesTest {

    private static final UUID OBSERVATION = UUID.randomUUID();

    @Test
    void publishesScoreboardAndPlayerListValuesOnlyToTheGlobalSink() {
        List<Object> global = new ArrayList<>();
        WatchValue<String> scoreboard = new WatchValue<>() {
            @Override
            public String key() {
                return "scoreboard";
            }

            @Override
            public String read() {
                return "side=7";
            }

            @Override
            public List<Object> packets(String reading) {
                return List.of("scoreboard:" + reading);
            }
        };
        ArgusPlatform platform = platform(values -> List.of(scoreboard));
        GlobalValues values = new GlobalValues(
                platform,
                (observationId, packet) -> {
                    assertEquals(OBSERVATION, observationId);
                    global.add(packet);
                },
                OBSERVATION,
                () -> Coverage.NOTHING,
                ScoreboardSource.mainBoard());

        values.tick();
        values.tick();

        assertEquals(List.of("scoreboard:side=7"), global);
    }

    private static ArgusPlatform platform(
            java.util.function.Function<Supplier<Coverage>, List<WatchValue<?>>> serverValues) {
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
            public List<WatchValue<?>> serverValues(Supplier<Coverage> coverage, ScoreboardSource source) {
                return serverValues.apply(coverage);
            }

            @Override
            public List<WatchValue<?>> worldValues(String world, Supplier<Coverage> coverage) {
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
            public Optional<List<BlockSample>> blockStates(String world, int chunkX, int chunkZ) {
                return Optional.empty();
            }

            @Override
            public Optional<BlockSample> blockState(String world, BlockPosition position) {
                return Optional.empty();
            }

            @Override
            public boolean chunkLoaded(String world, int chunkX, int chunkZ) {
                return false;
            }

            @Override
            public Object blockStateRemoved(BlockPosition position) {
                throw new UnsupportedOperationException();
            }
        };
    }
}
