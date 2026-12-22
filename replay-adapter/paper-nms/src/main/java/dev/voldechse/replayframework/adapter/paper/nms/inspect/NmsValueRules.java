package dev.voldechse.replayframework.adapter.paper.nms.inspect;

import static dev.voldechse.replayframework.adapter.inspect.FieldWalker.child;

import com.google.common.collect.Multimap;
import dev.voldechse.replayframework.adapter.inspect.FieldWalker;
import dev.voldechse.replayframework.adapter.inspect.ValueRule;
import dev.voldechse.replayframework.api.diagnostics.inspect.PacketField;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import java.util.List;
import java.util.Optional;
import java.util.function.BiFunction;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.Vec3i;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataSerializer;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Game types whose fields would not say what they are: references into
 * registries show their key, and text, NBT and items their content.
 */
final class NmsValueRules {

    private NmsValueRules() {
    }

    static List<ValueRule> all() {
        return List.of(
                rule(Identifier.class, (value, node) -> node.text(value.toString())),
                rule(ResourceKey.class, (value, node) -> node.text(value.identifier().toString())),
                rule(Holder.class, (value, node) -> holder(value, node)),
                rule(RegistryAccess.class, (value, node) -> node.text("(registries)")),
                rule(Registry.class, (value, node) -> node.text("(registry)")),
                rule(BlockState.class, (value, node) -> node.text(value.toString())),
                rule(Block.class, (value, node) -> node.text(BuiltInRegistries.BLOCK.getKey(value).toString())),
                rule(Item.class, (value, node) -> node.text(BuiltInRegistries.ITEM.getKey(value).toString())),
                rule(EntityType.class, (value, node) -> node.text(
                        String.valueOf(BuiltInRegistries.ENTITY_TYPE.getKey(value)))),
                rule(MobEffect.class, (value, node) -> node.text(
                        String.valueOf(BuiltInRegistries.MOB_EFFECT.getKey(value)))),
                rule(ParticleType.class, (value, node) -> node.text(
                        String.valueOf(BuiltInRegistries.PARTICLE_TYPE.getKey(value)))),
                rule(DataComponentType.class, (value, node) -> node.text(
                        String.valueOf(BuiltInRegistries.DATA_COMPONENT_TYPE.getKey(value)))),
                rule(EntityDataSerializer.class, (value, node) -> node.text(
                        "#" + EntityDataSerializers.getSerializedId(value))),
                rule(Vec3i.class, (value, node) -> node.text(value.toShortString())),
                rule(Component.class, (value, node) -> node.walk().node(node.name(), "Component", List.of(
                        child("text", value.getString()),
                        child("structure", value.toString())))),
                rule(Tag.class, (value, node) -> node.text(value.toString())),
                rule(ItemStack.class, (value, node) -> value.isEmpty()
                        ? node.text("empty")
                        : node.walk().node(node.name(), "ItemStack", List.of(
                                child("item", value.getItem()),
                                child("count", value.getCount()),
                                child("components", value.getComponentsPatch())))),
                rule(ByteBuf.class, (value, node) -> node.walk().field(node.name(), ByteBufUtil.getBytes(value))),
                rule(Multimap.class, (value, node) -> node.walk().field(node.name(), value.asMap())));
    }

    private static PacketField holder(Holder<?> holder, Node node) {
        Optional<? extends ResourceKey<?>> key = holder.unwrapKey();
        return key.isPresent()
                ? node.text(key.get().identifier().toString())
                : node.walk().field(node.name(), holder.value());
    }

    /** A rule for one class and its subclasses. */
    private static <T> ValueRule rule(Class<T> type, BiFunction<T, Node, PacketField> describe) {
        return (name, value, walk) -> type.isInstance(value)
                ? Optional.of(describe.apply(type.cast(value), new Node(name, type.getSimpleName(), walk)))
                : Optional.empty();
    }

    private record Node(String name, String type, FieldWalker.Walk walk) {

        PacketField text(String value) {
            return walk.leaf(name, type, value);
        }
    }
}
