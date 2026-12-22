package dev.voldechse.replayframework.adapter.paper.v26_3.state;

import dev.voldechse.replayframework.adapter.paper.argus.platform.SubjectSample;
import dev.voldechse.replayframework.adapter.paper.state.StateAspect;
import dev.voldechse.replayframework.api.playback.RecordedSubject;
import dev.voldechse.replayframework.api.playback.SubjectState;
import java.util.List;
import java.util.Optional;
import net.minecraft.network.protocol.game.ClientboundSetHealthPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

/**
 * A player's health and food. The server always sends them to the player,
 * so the recording gets them from its connection, and they are read here for
 * a checkpoint and for the first reading of the player.
 */
final class Paper26_3VitalsAspect implements StateAspect<Entity, Paper26_3VitalsAspect.Reading> {

    record Reading(float health, int food, float saturation) {
    }

    @Override
    public RecordedSubject.Kind kind() {
        return RecordedSubject.Kind.PLAYER;
    }

    @Override
    public boolean appliesTo(Entity subject) {
        return subject instanceof ServerPlayer;
    }

    @Override
    public Optional<SubjectSample.Cadence> cadence() {
        return Optional.empty();
    }

    @Override
    public long signature(Entity subject) {
        throw new UnsupportedOperationException("the server sends vitals by itself");
    }

    @Override
    public Reading read(Entity subject) {
        ServerPlayer player = (ServerPlayer) subject;
        return new Reading(
                player.getHealth(), player.getFoodData().getFoodLevel(), player.getFoodData().getSaturationLevel());
    }

    @Override
    public List<Object> packets(Reading reading) {
        return List.of(new ClientboundSetHealthPacket(reading.health(), reading.food(), reading.saturation()));
    }

    @Override
    public Decoding decoding() {
        return new Decoding() {
            private Optional<SubjectState.Vitals> vitals = Optional.empty();

            @Override
            public boolean accept(Object packet) {
                if (packet instanceof ClientboundSetHealthPacket health) {
                    vitals = Optional.of(new SubjectState.Vitals(
                            health.getHealth(), health.getFood(), health.getSaturation()));
                    return true;
                }
                return false;
            }

            @Override
            public void finish(SubjectState.Builder state) {
                vitals.ifPresent(value -> state.put(SubjectState.VITALS, value));
            }
        };
    }
}
