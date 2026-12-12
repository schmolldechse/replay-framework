package dev.voldechse.replayframework.adapter.paper.v26_3.argus;

import dev.voldechse.replayframework.adapter.paper.argus.AmbientValue;
import dev.voldechse.replayframework.adapter.paper.argus.BorderValue;
import dev.voldechse.replayframework.adapter.paper.argus.ClockValue;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketCheckpointFamily;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.Holder;
import net.minecraft.network.protocol.game.ClientboundGameEventPacket;
import net.minecraft.network.protocol.game.ClientboundInitializeBorderPacket;
import net.minecraft.network.protocol.game.ClientboundSetDefaultSpawnPositionPacket;
import net.minecraft.network.protocol.game.ClientboundSetTimePacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.clock.ClockNetworkState;
import net.minecraft.world.clock.WorldClock;
import net.minecraft.world.level.storage.LevelData;

/**
 * The ambient values of a Paper 26.3 level. The server announces them only to
 * listed players, which eyes are not.
 */
public final class Paper26_3AmbientValues {

    private Paper26_3AmbientValues() {
    }

    public static List<AmbientValue<?>> of(ServerLevel level) {
        return List.of(new Spawn(level), new Border(level), new Clocks(level), new Weather(level));
    }

    private record Spawn(ServerLevel level) implements AmbientValue<LevelData.RespawnData> {

        @Override
        public String key() {
            return "spawn";
        }

        @Override
        public PacketCheckpointFamily family() {
            return PacketCheckpointFamily.DIMENSION_SPAWN;
        }

        @Override
        public LevelData.RespawnData read() {
            return level.getRespawnData();
        }

        @Override
        public List<Object> packets(LevelData.RespawnData spawn) {
            return List.of(new ClientboundSetDefaultSpawnPositionPacket(spawn));
        }
    }

    private static final class Border extends BorderValue<ClientboundInitializeBorderPacket> {

        private final ServerLevel level;

        private Border(ServerLevel level) {
            this.level = level;
        }

        @Override
        public Reading<ClientboundInitializeBorderPacket> read() {
            ClientboundInitializeBorderPacket packet = new ClientboundInitializeBorderPacket(level.getWorldBorder());
            return new Reading<>(
                    level.getGameTime(),
                    packet.getNewCenterX(),
                    packet.getNewCenterZ(),
                    packet.getNewSize(),
                    packet.getLerpTime(),
                    packet.getNewAbsoluteMaxSize(),
                    packet.getWarningBlocks(),
                    packet.getWarningTime(),
                    packet);
        }
    }

    private static final class Clocks extends ClockValue<Holder<WorldClock>> {

        private final ServerLevel level;

        private Clocks(ServerLevel level) {
            this.level = level;
        }

        @Override
        public Reading<Holder<WorldClock>> read() {
            // Paper keeps the clocks per world unless time.affects-all-worlds is
            // set; the level knows which clock manager is its own.
            ClientboundSetTimePacket full = level.clockManager().createFullSyncPacket();
            Map<Holder<WorldClock>, Clock> clocks = new HashMap<>();
            full.clockUpdates().forEach((clock, state) -> clocks.put(
                    clock, new Clock(state.totalTicks(), state.partialTick(), state.rate())));
            return new Reading<>(full.gameTime(), clocks);
        }

        @Override
        public List<Object> packets(Reading<Holder<WorldClock>> reading) {
            Map<Holder<WorldClock>, ClockNetworkState> states = new HashMap<>();
            reading.clocks().forEach((clock, value) -> states.put(
                    clock, new ClockNetworkState(value.totalTicks(), value.partialTick(), value.rate())));
            return List.of(new ClientboundSetTimePacket(reading.gameTime(), states));
        }
    }

    /** The packets of {@code PlayerList.sendLevelInfo}, also for clear weather. */
    private record Weather(ServerLevel level) implements AmbientValue<Weather.Reading> {

        record Reading(boolean raining, float rainLevel, float thunderLevel) {
        }

        @Override
        public String key() {
            return "weather";
        }

        @Override
        public Reading read() {
            return new Reading(level.isRaining(), level.rainLevel, level.thunderLevel);
        }

        @Override
        public List<Object> packets(Reading reading) {
            // Starting and stopping reset the client's rain level, so the levels follow.
            return List.of(
                    new ClientboundGameEventPacket(
                            reading.raining()
                                    ? ClientboundGameEventPacket.START_RAINING
                                    : ClientboundGameEventPacket.STOP_RAINING,
                            0.0F),
                    new ClientboundGameEventPacket(
                            ClientboundGameEventPacket.RAIN_LEVEL_CHANGE, reading.rainLevel()),
                    new ClientboundGameEventPacket(
                            ClientboundGameEventPacket.THUNDER_LEVEL_CHANGE, reading.thunderLevel()));
        }
    }
}
