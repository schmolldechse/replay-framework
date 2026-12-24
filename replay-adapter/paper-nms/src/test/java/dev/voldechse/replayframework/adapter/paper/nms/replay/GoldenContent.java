package dev.voldechse.replayframework.adapter.paper.nms.replay;

import dev.voldechse.replayframework.adapter.content.RecordedScene;
import dev.voldechse.replayframework.adapter.paper.nms.content.NmsRecordedContent;
import dev.voldechse.replayframework.adapter.paper.nms.numbers.NmsPacketDecoder;
import dev.voldechse.replayframework.adapter.paper.nms.release.PacketFixtures;
import dev.voldechse.replayframework.api.recording.BlockPosition;
import dev.voldechse.replayframework.api.replay.content.RecordedEntity;
import dev.voldechse.replayframework.api.replay.content.RecordedPlayer;
import dev.voldechse.replayframework.api.replay.content.RecordedSubject;
import dev.voldechse.replayframework.api.replay.content.SubjectState;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpoint;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpointReader;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import dev.voldechse.replayframework.format.segment.ReplaySegmentReader;
import dev.voldechse.replayframework.format.track.TrackSpec;
import dev.voldechse.replayframework.format.track.subject.SubjectSpec;
import dev.voldechse.replayframework.format.track.type.ContainerTrack;
import dev.voldechse.replayframework.format.track.type.GlobalTrack;
import dev.voldechse.replayframework.format.track.type.SubjectTrack;
import dev.voldechse.replayframework.format.track.type.WorldTrack;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.TreeSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundDamageEventPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundLevelEventPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundSetEquipmentPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.LevelEvent;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerFactory;
import org.bukkit.craftbukkit.inventory.CraftItemStack;
import org.bukkit.potion.PotionEffect;

/** Says in words what an adapter reads from a replay: at every checkpoint, at its end, and in its packets. */
final class GoldenContent {

    private final Path files;
    private final ReplayManifest manifest;
    private final NmsRecordedContent content;
    private final NmsPacketDecoder decoder;
    private final RegistryAccess server;
    private final StringBuilder text = new StringBuilder();

    GoldenContent(Path files, ReplayManifest manifest, NmsRecordedContent content, NmsPacketDecoder decoder,
            RegistryAccess server) {
        this.files = files;
        this.manifest = manifest;
        this.content = content;
        this.decoder = decoder;
        this.server = server;
    }

    String describe() throws IOException {
        for (int barrier = 0; barrier < manifest.barriers().size(); barrier++) {
            line("== checkpoint " + barrier);
            moment(checkpoint(barrier));
        }
        line("== end");
        Map<TrackSpec, List<RawPacketFrame>> played = checkpoint(0);
        for (TrackSpec track : manifest.tracks()) {
            played.get(track).addAll(segments(track));
        }
        moment(played);
        line("== packets");
        packets(played.values());
        return text.toString();
    }

    private void moment(Map<TrackSpec, List<RawPacketFrame>> frames) {
        List<RawPacketFrame> global = frames.get(manifest.tracks().stream()
                .filter(GlobalTrack.class::isInstance).findFirst().orElseThrow());
        for (TrackSpec track : manifest.tracks()) {
            switch (track) {
                case WorldTrack world -> scene(content.scene(world.world(), global, frames.get(track)));
                case SubjectTrack subject ->
                        state(subject.displayName(), content.subject(recorded(subject.subject()), frames.get(track)));
                case ContainerTrack containers -> containers(frames.get(track));
                default -> { }
            }
        }
    }

    private static RecordedSubject recorded(SubjectSpec subject) {
        return switch (subject) {
            case SubjectSpec.Player player -> RecordedSubject.player(player.id());
            case SubjectSpec.Entity entity -> RecordedSubject.entity(entity.id());
        };
    }

    private void scene(RecordedScene scene) {
        scene.players().stream().sorted(Comparator.comparing(RecordedPlayer::name)).forEach(player ->
                line("player " + player.name() + player.location().map(at -> " at " + at(at)).orElse(" elsewhere")));
        scene.entities().stream().map(this::entity).sorted().forEach(this::line);
    }

    private String entity(RecordedEntity entity) {
        List<String> worn = entity.equipment().entrySet().stream()
                .map(slot -> slot.getKey() + "=" + item(slot.getValue())).sorted().toList();
        return "entity " + entity.type().asString() + " at " + at(entity.location())
                + " health " + (entity.health().isPresent() ? number(entity.health().getAsDouble()) : "-")
                + " wears " + worn + " effects " + effects(entity.effects());
    }

    private void containers(List<RawPacketFrame> frames) {
        TreeSet<Long> positions = new TreeSet<>();
        for (RawPacketFrame frame : frames) {
            if (decoder.decode(frame) instanceof ClientboundBlockEntityDataPacket block) {
                positions.add(block.getPos().asLong());
            }
        }
        for (long position : positions) {
            BlockPos at = BlockPos.of(position);
            state("block " + at.toShortString(),
                    content.block(new BlockPosition(at.getX(), at.getY(), at.getZ()), frames));
        }
    }

    private void state(String of, Optional<SubjectState> state) {
        if (state.isEmpty()) {
            line("state " + of + " none");
            return;
        }
        state.get().sections().forEach(section -> line("state " + of + " " + section.id().value() + " "
                + section.items().stream().filter(Objects::nonNull).filter(item -> !item.isEmpty())
                        .map(GoldenContent::item).toList()
                + (section.selected().isPresent() ? " selected " + section.selected().getAsInt() : "")));
        state.get().aspect(SubjectState.VITALS).ifPresent(vitals -> line("state " + of
                + " health " + vitals.health() + " food " + vitals.food() + " saturation " + vitals.saturation()));
        state.get().aspect(SubjectState.EXPERIENCE).ifPresent(experience ->
                line("state " + of + " level " + experience.level()));
        state.get().aspect(SubjectState.EFFECTS).ifPresent(effects ->
                line("state " + of + " effects " + effects(effects.effects())));
    }

    /** Everything the packets refer to by a number of the recording server, and how many there are of each type. */
    private void packets(Collection<List<RawPacketFrame>> tracks) {
        Map<String, TreeSet<String>> referred = new TreeMap<>();
        Map<String, Integer> counts = new TreeMap<>();
        for (List<RawPacketFrame> frames : tracks) {
            for (RawPacketFrame frame : frames) {
                Packet<?> packet = decoder.decode(frame);
                counts.merge(packet.type().id().getPath(), 1, Integer::sum);
                refers(packet, referred);
            }
        }
        referred.forEach((what, names) -> line(what + " " + names));
        counts.forEach((packet, count) -> line(packet + " x" + count));
    }

    private void refers(Packet<?> packet, Map<String, TreeSet<String>> referred) {
        switch (packet) {
            case ClientboundLevelChunkWithLightPacket chunk -> {
                FriendlyByteBuf sections = PacketFixtures.sections(chunk);
                PalettedContainerFactory containers = PalettedContainerFactory.create(server);
                while (sections.isReadable()) {
                    sections.skipBytes(2 * Short.BYTES);
                    containers.createForBlockStates().read(sections);
                    PalettedContainer<Holder<Biome>> biomes = containers.createForBiomes();
                    biomes.read(sections);
                    note(referred, "biome", name(biomes.get(0, 0, 0)));
                }
            }
            case ClientboundSetEntityDataPacket data -> data.packedItems().forEach(value -> {
                if (value.value() instanceof Holder<?> variant) {
                    note(referred, "variant", name(variant));
                }
            });
            case ClientboundSetEquipmentPacket equipment -> equipment.getSlots().forEach(slot -> {
                var trim = slot.getSecond().get(DataComponents.TRIM);
                if (trim != null) {
                    note(referred, "trim", name(trim.pattern()) + " of " + name(trim.material()));
                }
            });
            case ClientboundDamageEventPacket damage -> note(referred, "damage", name(damage.sourceType()));
            case ClientboundLevelEventPacket event when event.getType() == LevelEvent.SOUND_PLAY_JUKEBOX_SONG ->
                    note(referred, "song", name(server.lookupOrThrow(Registries.JUKEBOX_SONG).asHolderIdMap()
                            .byIdOrThrow(event.getData())));
            case ClientboundSystemChatPacket chat -> note(referred, "chat", chat.content().getString());
            default -> { }
        }
    }

    private static void note(Map<String, TreeSet<String>> referred, String what, String name) {
        referred.computeIfAbsent(what, added -> new TreeSet<>()).add(name);
    }

    private static String name(Holder<?> holder) {
        return holder.unwrapKey().orElseThrow().identifier().toString();
    }

    private static String item(org.bukkit.inventory.ItemStack bukkit) {
        ItemStack item = CraftItemStack.asNMSCopy(bukkit);
        List<String> enchantments = item.getEnchantments().entrySet().stream()
                .map(level -> name(level.getKey()) + " " + level.getIntValue()).sorted().toList();
        return item.getCount() + " " + name(item.typeHolder()) + (enchantments.isEmpty() ? "" : " " + enchantments);
    }

    private static List<String> effects(List<PotionEffect> effects) {
        return effects.stream()
                .map(effect -> effect.getType().getKey() + " " + effect.getAmplifier() + " for " + effect.getDuration())
                .sorted()
                .toList();
    }

    private static String at(RecordedPlayer.Location at) {
        return at.world().asString() + " " + number(at.x()) + " " + number(at.y()) + " " + number(at.z());
    }

    private static String number(double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }

    private void line(String line) {
        text.append(line).append('\n');
    }

    /** The frames that restore every track at a barrier. A checkpoint may hold only what changed since its base. */
    private Map<TrackSpec, List<RawPacketFrame>> checkpoint(int barrier) throws IOException {
        Map<TrackSpec, List<RawPacketFrame>> frames = new LinkedHashMap<>();
        for (TrackSpec track : manifest.tracks()) {
            List<RawPacketFrame> restored = new ArrayList<>();
            Optional<ReplayCheckpoint> found = read(track, barrier);
            if (found.isPresent()) {
                ReplayCheckpoint checkpoint = found.get();
                restored.addAll(checkpoint.base().isPresent()
                        ? checkpoint.on(read(track, checkpoint.base().getAsInt()).orElseThrow()).frames()
                        : checkpoint.frames());
            }
            frames.put(track, restored);
        }
        return frames;
    }

    private Optional<ReplayCheckpoint> read(TrackSpec track, int barrier) throws IOException {
        String path = "%s/checkpoints/%08d.checkpoint".formatted(track.directory(), barrier);
        return manifest.files(track).stream().anyMatch(file -> file.path().equals(path))
                ? Optional.of(new ReplayCheckpointReader().read(files.resolve(path)))
                : Optional.empty();
    }

    private List<RawPacketFrame> segments(TrackSpec track) throws IOException {
        List<RawPacketFrame> frames = new ArrayList<>();
        for (ReplayManifest.ArtifactFile file : manifest.files(track)) {
            if (file.type() == ReplayManifest.ArtifactType.SEGMENT) {
                frames.addAll(new ReplaySegmentReader().read(files.resolve(file.path())).frames());
            }
        }
        return frames;
    }
}
