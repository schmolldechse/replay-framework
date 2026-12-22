package dev.voldechse.replayframework.adapter.paper.v26_3.state;

import dev.voldechse.replayframework.adapter.paper.argus.platform.SubjectSample;
import dev.voldechse.replayframework.adapter.paper.state.StateAspect;
import dev.voldechse.replayframework.api.playback.RecordedSubject;
import dev.voldechse.replayframework.api.playback.SubjectState;
import java.util.List;
import java.util.Optional;
import net.minecraft.network.protocol.game.ClientboundSetExperiencePacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

/**
 * A player's experience. Like health, the server always sends it to the
 * player, so the recording gets it from its connection.
 */
final class Paper26_3ExperienceAspect implements StateAspect<Entity, Paper26_3ExperienceAspect.Reading> {

    record Reading(float progress, int total, int level) {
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
        throw new UnsupportedOperationException("the server sends experience by itself");
    }

    @Override
    public Reading read(Entity subject) {
        ServerPlayer player = (ServerPlayer) subject;
        return new Reading(player.experienceProgress, player.totalExperience, player.experienceLevel);
    }

    @Override
    public List<Object> packets(Reading reading) {
        return List.of(new ClientboundSetExperiencePacket(reading.progress(), reading.total(), reading.level()));
    }

    @Override
    public Decoding decoding() {
        return new Decoding() {
            private Optional<SubjectState.Experience> experience = Optional.empty();

            @Override
            public boolean accept(Object packet) {
                if (packet instanceof ClientboundSetExperiencePacket xp) {
                    experience = Optional.of(new SubjectState.Experience(
                            xp.getExperienceLevel(), xp.getExperienceProgress(), xp.getTotalExperience()));
                    return true;
                }
                return false;
            }

            @Override
            public void finish(SubjectState.Builder state) {
                experience.ifPresent(value -> state.put(SubjectState.EXPERIENCE, value));
            }
        };
    }
}
