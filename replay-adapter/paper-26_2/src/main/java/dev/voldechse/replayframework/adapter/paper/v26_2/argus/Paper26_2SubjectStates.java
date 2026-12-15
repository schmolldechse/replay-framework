package dev.voldechse.replayframework.adapter.paper.v26_2.argus;

import dev.voldechse.replayframework.adapter.CaptureSubject;
import dev.voldechse.replayframework.adapter.paper.argus.SubjectSample;
import dev.voldechse.replayframework.adapter.paper.v26_2.state.Paper26_2StateAspects;
import dev.voldechse.replayframework.format.track.TrackSubject;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;

/**
 * Looks at the subjects of a Paper 26.2 level and hands what it sees to the
 * {@linkplain Paper26_2StateAspects aspects}, which know what a subject's
 * state is and how it is recorded.
 *
 * <p>Called on the server thread. The packets hold copies of the items, so
 * they can be encoded later on another thread.</p>
 */
public final class Paper26_2SubjectStates {

    private Paper26_2SubjectStates() {
    }

    /**
     * Looks at the subjects of a level inside the areas that are due at a cadence, for Argus.
     * Players are looked at every tick, as they are the subjects whose state changes
     * that often; every other subject at the sampling interval.
     */
    public static List<SubjectSample> samples(ServerLevel level, List<AABB> areas, SubjectSample.Cadence cadence) {
        List<SubjectSample> samples = new ArrayList<>();
        if (cadence == SubjectSample.Cadence.EVERY_TICK) {
            for (ServerPlayer player : level.players()) {
                if (inside(areas, player)) {
                    Paper26_2StateAspects.ALL.sample(player, subject(player), cadence).ifPresent(samples::add);
                }
            }
            return samples;
        }
        for (AABB area : areas) {
            for (Entity entity : level.getEntities(
                    (Entity) null, area, entity -> Paper26_2StateAspects.ALL.isSampled(entity, cadence))) {
                Paper26_2StateAspects.ALL.sample(entity, subject(entity), cadence).ifPresent(samples::add);
            }
        }
        return samples;
    }

    /**
     * The complete state of one player, independent of the chunks selected by
     * a checkpoint. A player in the middle of a world change can be outside
     * every selected chunk; its state still belongs to the checkpoint.
     */
    public static java.util.Optional<Subject> snapshotPlayer(ServerPlayer player) {
        java.util.Objects.requireNonNull(player, "player");
        List<Object> packets = Paper26_2StateAspects.ALL.snapshot(player);
        if (packets.isEmpty()) {
            return java.util.Optional.empty();
        }
        List<Packet<?>> typed = new ArrayList<>(packets.size());
        packets.forEach(packet -> typed.add((Packet<?>) packet));
        return java.util.Optional.of(new Subject(subject(player), typed));
    }

    /** The complete state of every subject of a level that the scope contains, for a checkpoint. */
    public static List<Subject> snapshot(ServerLevel level, Predicate<Entity> inScope) {
        List<Subject> subjects = new ArrayList<>();
        for (Entity entity : level.getAllEntities()) {
            if (!inScope.test(entity)) {
                continue;
            }
            List<Object> packets = Paper26_2StateAspects.ALL.snapshot(entity);
            if (!packets.isEmpty()) {
                List<Packet<?>> typed = new ArrayList<>(packets.size());
                packets.forEach(packet -> typed.add((Packet<?>) packet));
                subjects.add(new Subject(subject(entity), typed));
            }
        }
        return subjects;
    }

    private static CaptureSubject subject(Entity entity) {
        if (entity instanceof ServerPlayer player) {
            return new CaptureSubject(TrackSubject.player(player.getUUID()), player.getGameProfile().name());
        }
        String label = entity.getCustomName() != null ? entity.getCustomName().getString() : "";
        return new CaptureSubject(
                TrackSubject.entity(entity.getUUID()),
                label,
                Optional.of(BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString()));
    }

    private static boolean inside(List<AABB> areas, Entity entity) {
        for (AABB area : areas) {
            if (area.contains(entity.position())) {
                return true;
            }
        }
        return false;
    }

    /**
     * The complete state of one subject.
     *
     * @param subject the subject
     * @param packets its native packets
     */
    public record Subject(CaptureSubject subject, List<Packet<?>> packets) {
        public Subject {
            packets = List.copyOf(packets);
        }
    }
}
