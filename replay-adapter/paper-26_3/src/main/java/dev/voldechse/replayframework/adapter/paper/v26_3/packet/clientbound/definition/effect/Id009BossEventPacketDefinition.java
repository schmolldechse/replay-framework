package dev.voldechse.replayframework.adapter.paper.v26_3.packet.clientbound.definition.effect;

import dev.voldechse.replayframework.adapter.IncompatibleAdapterException;
import dev.voldechse.replayframework.adapter.CaptureContext;
import dev.voldechse.replayframework.adapter.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.capture.BossBarCaptureState;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketCaptureState;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketDelivery;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.CaptureAudience;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.RebuildingPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ValueRewriteResult;
import dev.voldechse.replayframework.adapter.paper.v26_3.playback.Paper26_3ReplayPacketRewriter;
import io.papermc.paper.adventure.PaperAdventure;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import net.kyori.adventure.bossbar.BossBar;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundBossEventPacket;
import net.minecraft.world.BossEvent;

/**
 * Complete read/rewrite/rebuild contract for {@code minecraft:boss_event}.
 *
 * <p>The UUID identifies a client-side boss-bar lifecycle rather than an
 * entity or profile. It must nevertheless be rewritten consistently for the
 * add, update and remove operations so replay bars cannot collide with the
 * observer's live bars.</p>
 */
final class Id009BossEventPacketDefinition extends RebuildingPacketDefinition<
        Paper26_3ReplayPacketRewriter,
        ClientboundBossEventPacket,
        Id009BossEventPacketDefinition.Value> {

    static final int PACKET_ID = 0x09;
    static final String IDENTIFIER = "minecraft:boss_event";

    Id009BossEventPacketDefinition() {
        super(
                PACKET_ID,
                IDENTIFIER,
                PacketClassification.stateful(
                        PacketDescriptor.PlaybackScope.REWRITE_IDENTITIES),
                ClientboundBossEventPacket.class);
    }

    @Override
    public java.util.Optional<
            dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketCheckpointFamily> checkpointFamily() {
        return java.util.Optional.of(
                dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketCheckpointFamily.GLOBAL_STATE);
    }

    @Override
    public CaptureContext captureContext(
            Object decodedPacket,
            PacketDescriptor descriptor,
            UUID connectionId,
            PacketCaptureState state,
            long serverTick) {
        Value value = read(ClientboundBossEventPacket.class.cast(decodedPacket));
        String world = state.world(connectionId).orElse(null);
        if (world != null) {
            BossBarCaptureState bars = state.bossBars();
            Operation operation = value.operation();
            if (operation instanceof Add add) {
                bars.add(connectionId, world, value.id(), bar(add));
            } else if (operation instanceof Remove) {
                bars.remove(connectionId, value.id());
            } else if (operation instanceof UpdateProgress update) {
                bars.update(value.id(), bar -> bar.progress(update.progress()));
            } else if (operation instanceof UpdateName update) {
                bars.update(value.id(), bar -> bar.name(PaperAdventure.asAdventure(update.name())));
            } else if (operation instanceof UpdateStyle update) {
                bars.update(value.id(), bar -> bar
                        .color(BossBar.Color.valueOf(update.color().name()))
                        .overlay(BossBar.Overlay.valueOf(update.overlay().name())));
            } else if (operation instanceof UpdateProperties update) {
                bars.update(value.id(), bar -> {
                    flag(bar, BossBar.Flag.DARKEN_SCREEN, update.darkenScreen());
                    flag(bar, BossBar.Flag.PLAY_BOSS_MUSIC, update.playMusic());
                    flag(bar, BossBar.Flag.CREATE_WORLD_FOG, update.createWorldFog());
                });
            }
        }
        return super.captureContext(decodedPacket, descriptor, connectionId, state, serverTick);
    }

    @Override
    public boolean suppressesRecipientState(
            Object decodedPacket,
            PacketCaptureState state,
            long serverTick,
            String recipientWorld) {
        return suppresses(ClientboundBossEventPacket.class.cast(decodedPacket), state, recipientWorld);
    }

    @Override
    public boolean suppressesObserved(
            Object decodedPacket,
            PacketCaptureState state,
            long serverTick,
            String world) {
        return suppresses(ClientboundBossEventPacket.class.cast(decodedPacket), state, world);
    }

    private boolean suppresses(
            ClientboundBossEventPacket packet,
            PacketCaptureState state,
            String world) {
        Value value = read(packet);
        if (value.operation() instanceof Add) {
            return false;
        }
        if (world == null) {
            return true;
        }
        return !state.bossBars().activeInWorld(value.id(), world);
    }

    private static BossBar bar(Add add) {
        BossBar bar = BossBar.bossBar(
                PaperAdventure.asAdventure(add.name()),
                add.progress(),
                BossBar.Color.valueOf(add.color().name()),
                BossBar.Overlay.valueOf(add.overlay().name()));
        flag(bar, BossBar.Flag.DARKEN_SCREEN, add.darkenScreen());
        flag(bar, BossBar.Flag.PLAY_BOSS_MUSIC, add.playMusic());
        flag(bar, BossBar.Flag.CREATE_WORLD_FOG, add.createWorldFog());
        return bar;
    }

    private static void flag(BossBar bar, BossBar.Flag flag, boolean present) {
        if (present) {
            bar.addFlag(flag);
        } else {
            bar.removeFlag(flag);
        }
    }

    @Override
    protected Value read(ClientboundBossEventPacket packet) {
        AtomicReference<Value> value = new AtomicReference<>();
        packet.dispatch(new ClientboundBossEventPacket.Handler() {
            @Override
            public void add(
                    UUID id,
                    Component name,
                    float progress,
                    BossEvent.BossBarColor color,
                    BossEvent.BossBarOverlay overlay,
                    boolean darkenScreen,
                    boolean playMusic,
                    boolean createWorldFog) {
                complete(value, new Value(id, new Add(
                        name,
                        progress,
                        color,
                        overlay,
                        darkenScreen,
                        playMusic,
                        createWorldFog)));
            }

            @Override
            public void remove(UUID id) {
                complete(value, new Value(id, new Remove()));
            }

            @Override
            public void updateProgress(UUID id, float progress) {
                complete(value, new Value(id, new UpdateProgress(progress)));
            }

            @Override
            public void updateName(UUID id, Component name) {
                complete(value, new Value(id, new UpdateName(name)));
            }

            @Override
            public void updateStyle(
                    UUID id,
                    BossEvent.BossBarColor color,
                    BossEvent.BossBarOverlay overlay) {
                complete(value, new Value(id, new UpdateStyle(color, overlay)));
            }

            @Override
            public void updateProperties(
                    UUID id,
                    boolean darkenScreen,
                    boolean playMusic,
                    boolean createWorldFog) {
                complete(value, new Value(id, new UpdateProperties(
                        darkenScreen, playMusic, createWorldFog)));
            }
        });
        Value result = value.get();
        if (result == null) {
            throw new IncompatibleAdapterException(
                    "boss_event did not dispatch a supported operation");
        }
        return result;
    }

    @Override
    protected ValueRewriteResult<Value> rewrite(
            Value value,
            Paper26_3ReplayPacketRewriter context) {
        return ValueRewriteResult.send(new Value(
                context.mapUuid(value.id()), value.operation()));
    }

    @Override
    protected ClientboundBossEventPacket rebuild(Value value) {
        Operation operation = value.operation();
        if (operation instanceof Remove) {
            return ClientboundBossEventPacket.createRemovePacket(value.id());
        }
        if (operation instanceof Add add) {
            SnapshotBossEvent event = new SnapshotBossEvent(
                    value.id(), add.name(), add.color(), add.overlay());
            event.setProgress(add.progress());
            event.setDarkenScreen(add.darkenScreen());
            event.setPlayBossMusic(add.playMusic());
            event.setCreateWorldFog(add.createWorldFog());
            return ClientboundBossEventPacket.createAddPacket(event);
        }
        if (operation instanceof UpdateProgress update) {
            SnapshotBossEvent event = defaults(value.id());
            event.setProgress(update.progress());
            return ClientboundBossEventPacket.createUpdateProgressPacket(event);
        }
        if (operation instanceof UpdateName update) {
            SnapshotBossEvent event = new SnapshotBossEvent(
                    value.id(), update.name(),
                    BossEvent.BossBarColor.PINK,
                    BossEvent.BossBarOverlay.PROGRESS);
            return ClientboundBossEventPacket.createUpdateNamePacket(event);
        }
        if (operation instanceof UpdateStyle update) {
            SnapshotBossEvent event = new SnapshotBossEvent(
                    value.id(), Component.empty(), update.color(), update.overlay());
            return ClientboundBossEventPacket.createUpdateStylePacket(event);
        }
        if (operation instanceof UpdateProperties update) {
            SnapshotBossEvent event = defaults(value.id());
            event.setDarkenScreen(update.darkenScreen());
            event.setPlayBossMusic(update.playMusic());
            event.setCreateWorldFog(update.createWorldFog());
            return ClientboundBossEventPacket.createUpdatePropertiesPacket(event);
        }
        throw new IncompatibleAdapterException(
                "boss_event contains an unsupported operation "
                        + operation.getClass().getName());
    }

    private static SnapshotBossEvent defaults(UUID id) {
        return new SnapshotBossEvent(
                id,
                Component.empty(),
                BossEvent.BossBarColor.PINK,
                BossEvent.BossBarOverlay.PROGRESS);
    }

    private static void complete(AtomicReference<Value> target, Value value) {
        if (!target.compareAndSet(null, value)) {
            throw new IncompatibleAdapterException(
                    "boss_event dispatched more than one operation");
        }
    }

    record Value(UUID id, Operation operation) {
        Value {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(operation, "operation");
        }
    }

    sealed interface Operation permits
            Add, Remove, UpdateProgress, UpdateName, UpdateStyle, UpdateProperties {}

    record Add(
            Component name,
            float progress,
            BossEvent.BossBarColor color,
            BossEvent.BossBarOverlay overlay,
            boolean darkenScreen,
            boolean playMusic,
            boolean createWorldFog) implements Operation {
        Add {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(color, "color");
            Objects.requireNonNull(overlay, "overlay");
        }
    }

    record Remove() implements Operation {}

    record UpdateProgress(float progress) implements Operation {}

    record UpdateName(Component name) implements Operation {
        UpdateName {
            Objects.requireNonNull(name, "name");
        }
    }

    record UpdateStyle(
            BossEvent.BossBarColor color,
            BossEvent.BossBarOverlay overlay) implements Operation {
        UpdateStyle {
            Objects.requireNonNull(color, "color");
            Objects.requireNonNull(overlay, "overlay");
        }
    }

    record UpdateProperties(
            boolean darkenScreen,
            boolean playMusic,
            boolean createWorldFog) implements Operation {}

    /** Detached value carrier used only by the native packet factories. */
    private static final class SnapshotBossEvent extends BossEvent {
        private SnapshotBossEvent(
                UUID id,
                Component name,
                BossBarColor color,
                BossBarOverlay overlay) {
            super(id, name, color, overlay);
        }
    }

    /** One packet object for every player of the boss bar. */
    @Override
    public PacketDelivery packetDelivery() {
        return PacketDelivery.identicalPayload(CaptureAudience.SHARED_STATE);
    }
}
