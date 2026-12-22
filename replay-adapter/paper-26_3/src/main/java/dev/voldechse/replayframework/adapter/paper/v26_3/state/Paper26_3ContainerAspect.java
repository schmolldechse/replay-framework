package dev.voldechse.replayframework.adapter.paper.v26_3.state;

import dev.voldechse.replayframework.adapter.paper.argus.platform.SubjectSample;
import dev.voldechse.replayframework.adapter.paper.state.StateAspect;
import dev.voldechse.replayframework.api.playback.RecordedSubject;
import dev.voldechse.replayframework.api.playback.SubjectState;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.equine.AbstractChestedHorse;
import net.minecraft.world.entity.npc.InventoryCarrier;
import net.minecraft.world.entity.vehicle.ContainerEntity;
import net.minecraft.world.item.ItemStack;

/**
 * The content of an inventory no client receives without opening it:
 * villagers, wandering traders, piglins and allays carry one, chest and
 * hopper minecarts and chest boats are one, and donkeys, mules and llamas
 * have one once a chest is attached. It is carried by the packet the server
 * sends when the inventory is opened, and looked at when the server changes it.
 */
final class Paper26_3ContainerAspect implements StateAspect<Entity, List<ItemStack>> {

    @Override
    public RecordedSubject.Kind kind() {
        return RecordedSubject.Kind.ENTITY;
    }

    @Override
    public boolean appliesTo(Entity subject) {
        return items(subject).isPresent();
    }

    @Override
    public Optional<SubjectSample.Cadence> cadence() {
        return Optional.of(SubjectSample.Cadence.ON_CHANGE);
    }

    @Override
    public Object owner(Entity subject) {
        if (subject instanceof AbstractChestedHorse horse) {
            return horse.inventory;
        }
        if (subject instanceof InventoryCarrier carrier) {
            return carrier.getInventory();
        }
        return subject;
    }

    @Override
    public long signature(Entity subject) {
        return Paper26_3Items.signature(items(subject).orElseThrow());
    }

    @Override
    public List<ItemStack> read(Entity subject) {
        return Paper26_3Items.copies(items(subject).orElseThrow());
    }

    @Override
    public List<Object> packets(List<ItemStack> reading) {
        return List.of(new ClientboundContainerSetContentPacket(0, 0, Paper26_3Items.copies(reading), ItemStack.EMPTY));
    }

    @Override
    public Decoding decoding() {
        return new Decoding() {
            private List<ItemStack> container;

            @Override
            public boolean accept(Object packet) {
                if (packet instanceof ClientboundContainerSetContentPacket content) {
                    container = content.items();
                    return true;
                }
                return false;
            }

            @Override
            public void finish(SubjectState.Builder state) {
                if (container != null) {
                    state.put(SubjectState.CONTAINER, new SubjectState.Section(
                            SubjectState.CONTAINER.id(),
                            Paper26_3Items.bukkit(container.toArray(ItemStack[]::new)),
                            OptionalInt.empty()));
                }
            }
        };
    }

    /** The inventory of an entity that has state of its own. */
    private static Optional<List<ItemStack>> items(Entity entity) {
        if (entity instanceof ServerPlayer) {
            return Optional.empty();
        }
        if (entity instanceof AbstractChestedHorse horse) {
            return horse.hasChest() ? Optional.of(horse.inventory.getItems()) : Optional.empty();
        }
        if (entity instanceof ContainerEntity container) {
            return Optional.of(container.getItemStacks());
        }
        if (entity instanceof InventoryCarrier carrier) {
            return Optional.of(carrier.getInventory().getItems());
        }
        return Optional.empty();
    }
}
