package dev.voldechse.replayframework.adapter.paper.v26_3.argus;

import dev.voldechse.replayframework.adapter.paper.argus.AmbientValue;
import java.util.List;
import java.util.Map;
import net.minecraft.network.protocol.game.ClientboundGameEventPacket;
import net.minecraft.network.protocol.game.ClientboundSetTimePacket;
import net.minecraft.server.level.ServerLevel;

/**
 * The ambient values of a Paper 26.3 level. The server announces them only to
 * listed players, which eyes are not.
 */
public final class Paper26_3AmbientValues {

    private Paper26_3AmbientValues() {
    }

    public static List<AmbientValue<?>> of(ServerLevel level) {
        return List.of(new Time(level), new Weather(level));
    }

    /** The server synchronizes the game time once per second. */
    private record Time(ServerLevel level) implements AmbientValue<Long> {

        private static final long INTERVAL_TICKS = 20L;

        @Override
        public Long read() {
            return level.getGameTime();
        }

        @Override
        public List<Object> packets(Long gameTime) {
            return List.of(new ClientboundSetTimePacket(gameTime, Map.of()));
        }

        @Override
        public boolean changed(Long sent, Long current) {
            return current - sent >= INTERVAL_TICKS;
        }
    }

    /** The packets of {@code PlayerList.sendLevelInfo}, also for clear weather. */
    private record Weather(ServerLevel level) implements AmbientValue<Weather.Reading> {

        record Reading(boolean raining, float rainLevel, float thunderLevel) {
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
