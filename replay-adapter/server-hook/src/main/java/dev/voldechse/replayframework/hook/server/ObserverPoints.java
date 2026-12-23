package dev.voldechse.replayframework.hook.server;

import static dev.voldechse.replayframework.hook.point.Insertion.answerObserverFalse;
import static dev.voldechse.replayframework.hook.point.Insertion.readFalseForObserver;

import dev.voldechse.replayframework.hook.point.HookPoint;
import dev.voldechse.replayframework.hook.point.ServerMethod;
import java.util.List;

/** Where the server decides what an {@link dev.voldechse.replayframework.hook.Observer} is sent. */
final class ObserverPoints {

    static final List<HookPoint> ALL = List.of(
            // Whether anti-xray hides the blocks of a chunk from the player.
            ServerMethod.of("io/papermc/paper/antixray/ChunkPacketBlockControllerAntiXray", "shouldModify",
                            "(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/world/level/chunk/LevelChunk;)Z")
                    .atStart(answerObserverFalse(0)),
            // Whether an entity's tracker looks at how far above or below the player is.
            ServerMethod.of("net/minecraft/server/level/ChunkMap$TrackedEntity", "updatePlayer",
                            "(Lnet/minecraft/server/level/ServerPlayer;)V")
                    .afterRead("io/papermc/paper/configuration/WorldConfiguration$Entities$TrackingRangeY", "enabled",
                            readFalseForObserver(0)));

    private ObserverPoints() {
    }
}
