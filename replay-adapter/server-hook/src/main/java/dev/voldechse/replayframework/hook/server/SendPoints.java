package dev.voldechse.replayframework.hook.server;

import static dev.voldechse.replayframework.hook.point.Insertion.report;
import static dev.voldechse.replayframework.hook.point.Value.argument;
import static dev.voldechse.replayframework.hook.point.Value.called;
import static dev.voldechse.replayframework.hook.point.Value.field;
import static dev.voldechse.replayframework.hook.point.Value.returned;
import static dev.voldechse.replayframework.hook.point.Value.self;

import dev.voldechse.replayframework.hook.event.ServerEvent;
import dev.voldechse.replayframework.hook.point.HookPoint;
import dev.voldechse.replayframework.hook.point.ServerMethod;
import java.util.List;

/** Where the server sends what no observer of a recording receives. */
final class SendPoints {

    private static final String LEVEL = "net/minecraft/server/level/ServerLevel";
    private static final String EXPLOSION = "net/minecraft/world/level/ServerExplosion";
    private static final String PARTICLES = "net/minecraft/network/protocol/game/ClientboundLevelParticlesPacket";

    static final List<HookPoint> ALL = List.of(
            ServerMethod.of("net/minecraft/server/players/PlayerList", "broadcast",
                            "(Lnet/minecraft/world/entity/player/Player;DDDDLnet/minecraft/resources/ResourceKey;"
                                    + "Lnet/minecraft/network/protocol/Packet;)V")
                    .atStart(report(ServerEvent.SentAround.class,
                            argument(5), argument(1), argument(2), argument(3), argument(6))),
            ServerMethod.of(LEVEL, "destroyBlockProgress", "(ILnet/minecraft/core/BlockPos;I)V")
                    .atStart(report(ServerEvent.BlockBreaking.class, self(), argument(0), argument(1), argument(2))),
            ServerMethod.of("net/minecraft/server/level/ChunkMap$TrackedEntity", "sendToTrackingPlayersAndSelf",
                            "(Lnet/minecraft/network/protocol/Packet;)V")
                    .atStart(report(ServerEvent.SentToTrackers.class,
                            field("entity", "Lnet/minecraft/world/entity/Entity;"), argument(0))),
            ServerMethod.of("net/minecraft/server/level/ServerBossEvent", "addPlayer",
                            "(Lnet/minecraft/server/level/ServerPlayer;)V")
                    .atStart(report(ServerEvent.BossBarShown.class, self())),
            ServerMethod.of(LEVEL, "sendParticlesSource",
                            // 26.3
                            "(Ljava/util/List;Lnet/minecraft/world/entity/Entity;"
                                    + "Lnet/minecraft/core/particles/ParticleOptions;ZZDDDIDDDDDD"
                                    + "L" + PARTICLES + "$RandomizationType;)I",
                            // 26.2
                            "(Ljava/util/List;Lnet/minecraft/world/entity/Entity;"
                                    + "Lnet/minecraft/core/particles/ParticleOptions;ZZDDDIDDDD)I")
                    .afterCall(PARTICLES, "<init>",
                            report(ServerEvent.ParticlesSent.class, self(), argument(0), returned())),
            ServerMethod.of(LEVEL, "explode0",
                            "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/damagesource/DamageSource;"
                                    + "Lnet/minecraft/world/level/ExplosionDamageCalculator;DDDFZ"
                                    + "Lnet/minecraft/world/level/Level$ExplosionInteraction;"
                                    + "Lnet/minecraft/core/particles/ParticleOptions;"
                                    + "Lnet/minecraft/core/particles/ParticleOptions;"
                                    + "Lnet/minecraft/util/random/WeightedList;Lnet/minecraft/core/Holder;"
                                    + "Ljava/util/function/Consumer;)L" + EXPLOSION + ";")
                    .afterCall(EXPLOSION, "explode", report(ServerEvent.Exploded.class,
                            self(), called(), returned(), argument(0),
                            argument(9), argument(10), argument(11), argument(12))),
            ServerMethod.of(LEVEL, "globalLevelEvent", "(ILnet/minecraft/core/BlockPos;I)V")
                    .atStart(report(ServerEvent.AnnouncedToAll.class, self(), argument(0), argument(1), argument(2))));

    private SendPoints() {
    }
}
