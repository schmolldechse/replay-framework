package dev.voldechse.replayframework.hook.server;

import static dev.voldechse.replayframework.hook.point.Insertion.report;
import static dev.voldechse.replayframework.hook.point.Value.argument;
import static dev.voldechse.replayframework.hook.point.Value.self;

import dev.voldechse.replayframework.hook.event.ServerEvent;
import dev.voldechse.replayframework.hook.point.HookPoint;
import dev.voldechse.replayframework.hook.point.ServerMethod;
import java.util.List;

/** Where the server changes state that it does not send, or only sends to the player concerned. */
final class StatePoints {

    private static final String ENTITY = "net/minecraft/world/entity/Entity";
    private static final String LIVING_ENTITY = "net/minecraft/world/entity/LivingEntity";
    private static final String INVENTORY = "net/minecraft/world/SimpleContainer";
    private static final String CONTAINER_VEHICLE = "net/minecraft/world/entity/vehicle/ContainerEntity";

    static final List<HookPoint> ALL = List.of(
            ServerMethod.of("net/minecraft/world/level/Level", "blockEntityChanged",
                            "(Lnet/minecraft/core/BlockPos;)V")
                    .atStart(report(ServerEvent.BlockEntityChanged.class, self(), argument(0))),
            ServerMethod.of("net/minecraft/world/level/chunk/LevelChunk", "setBlockState",
                            "(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)"
                                    + "Lnet/minecraft/world/level/block/state/BlockState;")
                    .atStart(report(ServerEvent.BlockSet.class, self(), argument(0), argument(1))),
            // The item of a decorated pot is set without the pot marking itself changed.
            contents("net/minecraft/world/level/block/entity/DecoratedPotBlockEntity", "setTheItem",
                    "(Lnet/minecraft/world/item/ItemStack;)V"),
            contents(INVENTORY, "setChanged", "()V"),
            contents(INVENTORY, "removeItemNoUpdate", "(I)Lnet/minecraft/world/item/ItemStack;"),
            contents(CONTAINER_VEHICLE, "setChestVehicleItem", "(ILnet/minecraft/world/item/ItemStack;)V"),
            contents(CONTAINER_VEHICLE, "removeChestVehicleItem", "(II)Lnet/minecraft/world/item/ItemStack;"),
            contents(CONTAINER_VEHICLE, "removeChestVehicleItemNoUpdate", "(I)Lnet/minecraft/world/item/ItemStack;"),
            contents(CONTAINER_VEHICLE, "clearChestVehicleContent", "()V"),
            contents("net/minecraft/world/entity/vehicle/minecart/AbstractMinecartContainer", "setChanged", "()V"),
            contents("net/minecraft/world/entity/vehicle/boat/AbstractChestBoat", "setChanged", "()V"),
            ServerMethod.of(ENTITY, "load", "(Lnet/minecraft/world/level/storage/ValueInput;)V")
                    .atStart(report(ServerEvent.EntityLoading.class, self())),
            ServerMethod.of(ENTITY, "load", "(Lnet/minecraft/world/level/storage/ValueInput;)V")
                    .atEnd(report(ServerEvent.EntityLoaded.class, self())),
            // Every change of an entity's effects passes these three, except the loading of its data.
            ServerMethod.of(LIVING_ENTITY, "onEffectAdded",
                            "(Lnet/minecraft/world/effect/MobEffectInstance;Lnet/minecraft/world/entity/Entity;)V")
                    .atStart(report(ServerEvent.EffectActive.class, self(), argument(0))),
            ServerMethod.of(LIVING_ENTITY, "onEffectUpdated",
                            "(Lnet/minecraft/world/effect/MobEffectInstance;ZLnet/minecraft/world/entity/Entity;)V")
                    .atStart(report(ServerEvent.EffectActive.class, self(), argument(0))),
            ServerMethod.of(LIVING_ENTITY, "onEffectsRemoved", "(Ljava/util/Collection;)V")
                    .atStart(report(ServerEvent.EffectsEnded.class, self(), argument(0))));

    private StatePoints() {
    }

    private static HookPoint contents(String owner, String name, String descriptor) {
        return ServerMethod.of(owner, name, descriptor).atStart(report(ServerEvent.ContentsChanged.class, self()));
    }
}
