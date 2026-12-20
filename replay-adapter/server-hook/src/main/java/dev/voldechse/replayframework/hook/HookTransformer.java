package dev.voldechse.replayframework.hook;

import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassHierarchyResolver;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.CodeBuilder;
import java.lang.classfile.CodeElement;
import java.lang.classfile.MethodModel;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.Opcode;
import java.lang.classfile.CodeTransform;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * Inserts the call to {@link ServerHook} into one method: at its start, or
 * around one instruction of it.
 */
final class HookTransformer {

    private static final ClassDesc HOOK = ClassDesc.of("dev.voldechse.replayframework.hook.ServerHook");
    private static final ClassDesc OBJECT = ConstantDescs.CD_Object;

    /**
     * One method to hook.
     *
     * @param owner internal name of its class
     * @param name the method
     * @param descriptors its descriptor in each server version that differs,
     *                    so that a changed signature is not hooked
     * @param call loads the arguments and calls the hook at the start of the method
     * @param site the instruction the hook is placed around instead; then
     *             {@code call} is not used
     */
    record Target(String owner, String name, Set<String> descriptors, Consumer<CodeBuilder> call, Site site) {

        Target(String owner, String name, String descriptor, Consumer<CodeBuilder> call) {
            this(owner, name, Set.of(descriptor), call, null);
        }

        private boolean matches(MethodModel method) {
            return method.methodName().equalsString(name)
                    && descriptors.contains(method.methodType().stringValue());
        }

        /** Names the method in messages. */
        String method() {
            return owner.substring(owner.lastIndexOf('/') + 1) + '.' + name;
        }
    }

    /**
     * One instruction inside a method.
     *
     * @param matches finds the instruction
     * @param rewrite writes the instruction together with the hook's call
     */
    record Site(Predicate<CodeElement> matches, BiConsumer<CodeBuilder, CodeElement> rewrite) {
    }

    private static final String PARTICLE_PACKET =
            "net/minecraft/network/protocol/game/ClientboundLevelParticlesPacket";
    private static final String EXPLOSION = "net/minecraft/world/level/ServerExplosion";
    private static final ClassDesc OBSERVER = ClassDesc.of("dev.voldechse.replayframework.hook.Observer");

    /** The methods of Minecraft 26.2 and 26.3. */
    static final List<Target> SERVER = List.of(
            broadcast(
                    "net/minecraft/server/players/PlayerList",
                    "(Lnet/minecraft/world/entity/player/Player;DDDDLnet/minecraft/resources/ResourceKey;"
                            + "Lnet/minecraft/network/protocol/Packet;)V"),
            destroyBlockProgress(
                    "net/minecraft/server/level/ServerLevel",
                    "(ILnet/minecraft/core/BlockPos;I)V"),
            trackedSend(
                    "net/minecraft/server/level/ChunkMap$TrackedEntity",
                    "(Lnet/minecraft/network/protocol/Packet;)V",
                    "Lnet/minecraft/world/entity/Entity;"),
            bossBar(
                    "net/minecraft/server/level/ServerBossEvent",
                    "(Lnet/minecraft/server/level/ServerPlayer;)V"),
            particles(
                    "net/minecraft/server/level/ServerLevel",
                    Set.of(
                            // 26.3
                            "(Ljava/util/List;Lnet/minecraft/world/entity/Entity;"
                                    + "Lnet/minecraft/core/particles/ParticleOptions;ZZDDDIDDDDDD"
                                    + "L" + PARTICLE_PACKET + "$RandomizationType;)I",
                            // 26.2
                            "(Ljava/util/List;Lnet/minecraft/world/entity/Entity;"
                                    + "Lnet/minecraft/core/particles/ParticleOptions;ZZDDDIDDDD)I"),
                    PARTICLE_PACKET),
            explosion(
                    "net/minecraft/server/level/ServerLevel",
                    "(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/damagesource/DamageSource;"
                            + "Lnet/minecraft/world/level/ExplosionDamageCalculator;DDDFZ"
                            + "Lnet/minecraft/world/level/Level$ExplosionInteraction;"
                            + "Lnet/minecraft/core/particles/ParticleOptions;"
                            + "Lnet/minecraft/core/particles/ParticleOptions;"
                            + "Lnet/minecraft/util/random/WeightedList;Lnet/minecraft/core/Holder;"
                            + "Ljava/util/function/Consumer;)L" + EXPLOSION + ";",
                    EXPLOSION),
            globalLevelEvent(
                    "net/minecraft/server/level/ServerLevel",
                    "(ILnet/minecraft/core/BlockPos;I)V"),
            sendsTheRealWorld(
                    "io/papermc/paper/antixray/ChunkPacketBlockControllerAntiXray",
                    "(Lnet/minecraft/server/level/ServerPlayer;Lnet/minecraft/world/level/chunk/LevelChunk;)Z"),
            seesEveryHeight(
                    "net/minecraft/server/level/ChunkMap$TrackedEntity",
                    "(Lnet/minecraft/server/level/ServerPlayer;)V",
                    "io/papermc/paper/configuration/WorldConfiguration$Entities$TrackingRangeY"),
            // A block entity marked itself changed, and a block of a chunk is set.
            stateChanged("net/minecraft/world/level/Level", "blockEntityChanged",
                    "(Lnet/minecraft/core/BlockPos;)V", true, false),
            stateChanged("net/minecraft/world/level/chunk/LevelChunk", "setBlockState",
                    "(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;I)"
                            + "Lnet/minecraft/world/level/block/state/BlockState;", true, true),
            // The item of a decorated pot is set without the pot marking itself changed.
            stateChanged("net/minecraft/world/level/block/entity/DecoratedPotBlockEntity", "setTheItem",
                    "(Lnet/minecraft/world/item/ItemStack;)V", false, false),
            // The inventories of entities.
            stateChanged("net/minecraft/world/SimpleContainer", "setChanged", "()V", false, false),
            stateChanged("net/minecraft/world/SimpleContainer", "removeItemNoUpdate",
                    "(I)Lnet/minecraft/world/item/ItemStack;", false, false),
            stateChanged("net/minecraft/world/entity/vehicle/ContainerEntity", "setChestVehicleItem",
                    "(ILnet/minecraft/world/item/ItemStack;)V", false, false),
            stateChanged("net/minecraft/world/entity/vehicle/ContainerEntity", "removeChestVehicleItem",
                    "(II)Lnet/minecraft/world/item/ItemStack;", false, false),
            stateChanged("net/minecraft/world/entity/vehicle/ContainerEntity", "removeChestVehicleItemNoUpdate",
                    "(I)Lnet/minecraft/world/item/ItemStack;", false, false),
            stateChanged("net/minecraft/world/entity/vehicle/ContainerEntity", "clearChestVehicleContent",
                    "()V", false, false),
            stateChanged("net/minecraft/world/entity/vehicle/minecart/AbstractMinecartContainer", "setChanged",
                    "()V", false, false),
            stateChanged("net/minecraft/world/entity/vehicle/boat/AbstractChestBoat", "setChanged",
                    "()V", false, false),
            // Data from a command or a chunk is loaded into an entity.
            stateChanged("net/minecraft/world/entity/Entity", "load",
                    "(Lnet/minecraft/world/level/storage/ValueInput;)V", false, false));

    private HookTransformer() {
    }

    /**
     * {@code broadcast(except, x, y, z, range, dimension, packet)}: the
     * position is in the slots 2, 4 and 6, dimension and packet in 10 and 11.
     */
    static Target broadcast(String owner, String descriptor) {
        return new Target(owner, "broadcast", descriptor, code -> code
                .aload(10)
                .dload(2)
                .dload(4)
                .dload(6)
                .aload(11)
                .invokestatic(HOOK, "broadcast", MethodTypeDesc.of(
                        ConstantDescs.CD_void, OBJECT, ConstantDescs.CD_double, ConstantDescs.CD_double,
                        ConstantDescs.CD_double, OBJECT)));
    }

    /** {@code destroyBlockProgress(id, position, progress)} of the level itself. */
    static Target destroyBlockProgress(String owner, String descriptor) {
        return new Target(owner, "destroyBlockProgress", descriptor, code -> code
                .aload(0)
                .iload(1)
                .aload(2)
                .iload(3)
                .invokestatic(HOOK, "destroyBlockProgress", MethodTypeDesc.of(
                        ConstantDescs.CD_void, OBJECT, ConstantDescs.CD_int, OBJECT, ConstantDescs.CD_int)));
    }

    /**
     * {@code sendToTrackingPlayersAndSelf(packet)} of an entity's tracker,
     * whose field {@code entity} is the tracked entity.
     */
    static Target trackedSend(String owner, String descriptor, String entityType) {
        return new Target(owner, "sendToTrackingPlayersAndSelf", descriptor, code -> code
                .aload(0)
                .getfield(ClassDesc.ofInternalName(owner), "entity", ClassDesc.ofDescriptor(entityType))
                .aload(1)
                .invokestatic(HOOK, "trackedSend", MethodTypeDesc.of(ConstantDescs.CD_void, OBJECT, OBJECT)));
    }

    /** {@code addPlayer(player)} of a boss bar, which names the bar. */
    static Target bossBar(String owner, String descriptor) {
        return new Target(owner, "addPlayer", descriptor, code -> code
                .aload(0)
                .invokestatic(HOOK, "bossBar", MethodTypeDesc.of(ConstantDescs.CD_void, OBJECT)));
    }

    /**
     * The method that sends particles to a list of players: the hook gets the
     * packet as it is built, with the level and the list.
     */
    static Target particles(String owner, Set<String> descriptors, String packet) {
        return new Target(owner, "sendParticlesSource", descriptors, null, new Site(
                element -> element instanceof InvokeInstruction invoke
                        && invoke.opcode() == Opcode.INVOKESPECIAL
                        && invoke.owner().asInternalName().equals(packet)
                        && invoke.name().equalsString("<init>"),
                (code, element) -> code
                        .with(element)
                        .dup()
                        .aload(0)
                        .aload(1)
                        .invokestatic(HOOK, "particles", MethodTypeDesc.of(
                                ConstantDescs.CD_void, OBJECT, OBJECT, OBJECT))));
    }

    /**
     * {@code explode0}: the hook gets the explosion and the number of blocks
     * its {@code explode()} returns, with the particles and the sound the
     * method was called with (slots 13 to 16).
     */
    static Target explosion(String owner, String descriptor, String explosion) {
        return new Target(owner, "explode0", Set.of(descriptor), null, new Site(
                element -> element instanceof InvokeInstruction invoke
                        && invoke.owner().asInternalName().equals(explosion)
                        && invoke.name().equalsString("explode"),
                (code, element) -> code
                        .dup()
                        .with(element)
                        // explosion, blocks -> blocks, explosion, blocks
                        .dup_x1()
                        .aload(13)
                        .aload(14)
                        .aload(15)
                        .aload(16)
                        .aload(1)
                        .aload(0)
                        .invokestatic(HOOK, "explosion", MethodTypeDesc.of(
                                ConstantDescs.CD_void, OBJECT, ConstantDescs.CD_int, OBJECT, OBJECT,
                                OBJECT, OBJECT, OBJECT, OBJECT))));
    }

    /**
     * A method that changes state a recording keeps: the hook gets the object
     * the method belongs to, and the block position and state when it takes them.
     *
     * @param withPosition the first argument is a block position
     * @param withState the third argument is the block state being set
     */
    static Target stateChanged(String owner, String name, String descriptor, boolean withPosition,
            boolean withState) {
        return new Target(owner, name, descriptor, code -> {
            code.aload(0);
            if (withPosition) {
                code.aload(1);
            } else {
                code.aconst_null();
            }
            if (withState) {
                code.aload(2);
            } else {
                code.aconst_null();
            }
            code.invokestatic(HOOK, "stateChanged", MethodTypeDesc.of(
                    ConstantDescs.CD_void, OBJECT, OBJECT, OBJECT));
        });
    }

    /** {@code globalLevelEvent(type, position, data)} of the level. */
    static Target globalLevelEvent(String owner, String descriptor) {
        return new Target(owner, "globalLevelEvent", descriptor, code -> code
                .aload(0)
                .iload(1)
                .aload(2)
                .iload(3)
                .invokestatic(HOOK, "globalLevelEvent", MethodTypeDesc.of(
                        ConstantDescs.CD_void, OBJECT, ConstantDescs.CD_int, OBJECT, ConstantDescs.CD_int)));
    }

    /**
     * {@code shouldModify(player, chunk)} of Paper's anti-xray: an
     * {@link Observer} is never sent a hidden chunk, so it gets the world the
     * server has.
     */
    static Target sendsTheRealWorld(String owner, String descriptor) {
        return new Target(owner, "shouldModify", descriptor, code -> code
                .aload(1)
                .instanceOf(OBSERVER)
                .ifThen(block -> block.iconst_0().ireturn()));
    }

    /**
     * {@code updatePlayer(player)} of an entity's tracker: where it reads
     * whether the vertical tracking range is on, an {@link Observer} reads
     * "off", so it tracks the entities of its whole column.
     */
    static Target seesEveryHeight(String owner, String descriptor, String trackingRangeY) {
        return new Target(owner, "updatePlayer", Set.of(descriptor), null, new Site(
                element -> element instanceof FieldInstruction field
                        && field.opcode() == Opcode.GETFIELD
                        && field.owner().asInternalName().equals(trackingRangeY)
                        && field.name().equalsString("enabled"),
                (code, element) -> code
                        .with(element)
                        .aload(1)
                        .instanceOf(OBSERVER)
                        .iconst_1()
                        .ixor()
                        .iand()));
    }

    /**
     * Returns the changed class, or {@code null} when it does not have the
     * method with this descriptor, or the method lacks the target's
     * instruction.
     */
    static byte[] transform(Target target, byte[] original, ClassLoader loader) {
        ClassFile classFile = ClassFile.of(ClassFile.ClassHierarchyResolverOption.of(
                ClassHierarchyResolver.ofResourceParsing(loader)
                        .orElse(ClassHierarchyResolver.defaultResolver())));
        var parsed = classFile.parse(original);
        boolean present = parsed.methods().stream().anyMatch(target::matches);
        if (!present) {
            return null;
        }
        AtomicBoolean placed = new AtomicBoolean(target.site() == null);
        CodeTransform insert = new CodeTransform() {
            @Override
            public void atStart(CodeBuilder code) {
                if (target.site() == null) {
                    target.call().accept(code);
                }
            }

            @Override
            public void accept(CodeBuilder code, CodeElement element) {
                if (target.site() != null && target.site().matches().test(element)) {
                    target.site().rewrite().accept(code, element);
                    placed.set(true);
                } else {
                    code.with(element);
                }
            }
        };
        byte[] changed = classFile.transformClass(parsed, ClassTransform.transformingMethodBodies(
                target::matches,
                insert));
        // A method without the instruction is as unhooked as a missing method.
        return placed.get() ? changed : null;
    }
}
