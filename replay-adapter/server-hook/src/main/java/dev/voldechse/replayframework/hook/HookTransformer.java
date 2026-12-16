package dev.voldechse.replayframework.hook;

import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassHierarchyResolver;
import java.lang.classfile.ClassTransform;
import java.lang.classfile.CodeBuilder;
import java.lang.classfile.CodeElement;
import java.lang.classfile.CodeTransform;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.util.List;
import java.util.function.Consumer;

/** Inserts the call to {@link ServerHook} at the start of one method. */
final class HookTransformer {

    private static final ClassDesc HOOK = ClassDesc.of("dev.voldechse.replayframework.hook.ServerHook");
    private static final ClassDesc OBJECT = ConstantDescs.CD_Object;

    /**
     * One method to hook.
     *
     * @param owner internal name of its class
     * @param name the method
     * @param descriptor its descriptor, so that a changed signature is not hooked
     * @param call loads the arguments and calls the hook
     */
    record Target(String owner, String name, String descriptor, Consumer<CodeBuilder> call) {

        /** Names the method in messages. */
        String method() {
            return owner.substring(owner.lastIndexOf('/') + 1) + '.' + name;
        }
    }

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
                    "(Lnet/minecraft/server/level/ServerPlayer;)V"));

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
     * Returns the changed class, or {@code null} when it does not have the
     * method with this descriptor.
     */
    static byte[] transform(Target target, byte[] original, ClassLoader loader) {
        ClassFile classFile = ClassFile.of(ClassFile.ClassHierarchyResolverOption.of(
                ClassHierarchyResolver.ofResourceParsing(loader)
                        .orElse(ClassHierarchyResolver.defaultResolver())));
        var parsed = classFile.parse(original);
        boolean present = parsed.methods().stream().anyMatch(method ->
                method.methodName().equalsString(target.name())
                        && method.methodType().equalsString(target.descriptor()));
        if (!present) {
            return null;
        }
        CodeTransform insert = new CodeTransform() {
            @Override
            public void atStart(CodeBuilder code) {
                target.call().accept(code);
            }

            @Override
            public void accept(CodeBuilder code, CodeElement element) {
                code.with(element);
            }
        };
        return classFile.transformClass(parsed, ClassTransform.transformingMethodBodies(
                method -> method.methodName().equalsString(target.name())
                        && method.methodType().equalsString(target.descriptor()),
                insert));
    }
}
