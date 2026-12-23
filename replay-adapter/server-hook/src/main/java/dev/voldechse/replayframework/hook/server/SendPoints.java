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
    private static final String LEVEL_EVENT = "net/minecraft/network/protocol/game/ClientboundLevelEventPacket";
    private static final String FAR_LISTENERS = "getPlayersForGlobalSoundGamerule";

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
            // Paper sends these three to each player on its own, at a place it moves towards the player. It asks for
            // the players right before, and only then.
            ServerMethod.of("net/minecraft/world/entity/boss/wither/WitherBoss", "customServerAiStep",
                            "(Lnet/minecraft/server/level/ServerLevel;)V")
                    .afterCall(LEVEL, FAR_LISTENERS, report(ServerEvent.WitherSpawned.class, called(), self())),
            ServerMethod.of("net/minecraft/world/entity/boss/enderdragon/EnderDragon", "tickDeath", "()V")
                    .afterCall(LEVEL, FAR_LISTENERS, report(ServerEvent.DragonDied.class, called(), self())),
            ServerMethod.of("net/minecraft/world/item/EnderEyeItem", "useOn",
                            "(Lnet/minecraft/world/item/context/UseOnContext;)Lnet/minecraft/world/InteractionResult;")
                    .afterCall(LEVEL, FAR_LISTENERS, report(ServerEvent.EndPortalOpened.class, called(), argument(0))),
            // The server moves the horn towards each player, too.
            ServerMethod.of("net/minecraft/world/entity/raid/Raid", "playSound",
                            "(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/core/BlockPos;)V")
                    .atStart(report(ServerEvent.RaidHornBlown.class, argument(0), self(), argument(1))),
            ServerMethod.of("org/bukkit/craftbukkit/CraftWorld", "playEffect",
                            "(Lorg/bukkit/Location;Lorg/bukkit/Effect;II)V")
                    .afterCall(LEVEL_EVENT, "<init>",
                            report(ServerEvent.WorldEffectPlayed.class, self(), returned())));

    private SendPoints() {
    }
}
