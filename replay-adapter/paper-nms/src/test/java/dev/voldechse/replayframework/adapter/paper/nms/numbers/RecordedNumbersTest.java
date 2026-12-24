package dev.voldechse.replayframework.adapter.paper.nms.numbers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.IncompatibleAdapterException;
import dev.voldechse.replayframework.adapter.codec.MissingEntryException;
import dev.voldechse.replayframework.adapter.paper.nms.inspect.NmsPacketInspector;
import dev.voldechse.replayframework.adapter.paper.nms.protocol.NmsPlayProtocol;
import dev.voldechse.replayframework.adapter.paper.nms.release.PacketFixtures;
import dev.voldechse.replayframework.api.replay.content.MissingEntry;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.manifest.PayloadNumbers;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import net.kyori.adventure.key.Key;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.TagParser;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.VarInt;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundChunksBiomesPacket;
import net.minecraft.network.protocol.game.ClientboundDamageEventPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundLevelEventPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerInventoryPacket;
import net.minecraft.network.protocol.game.ClientboundSetTimePacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.network.syncher.EntityDataSerializer;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.resources.RegistryDataLoader;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.clock.ClockNetworkState;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.item.equipment.trim.ArmorTrim;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.LevelEvent;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerFactory;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** A replay is read on a server whose data packs changed since it was recorded. */
class RecordedNumbersTest {

    private static final RegistryAccess SERVER = ServerWithDataPack.registries();
    private static final PayloadNumbers BEFORE = ServerWithDataPack.before();
    /** The server had a data pack that is gone now. Its entries were the first and the last. */
    private static final PayloadNumbers WITH_GONE = withGone();
    private static final int WOLF = 23;

    private final Set<MissingEntry> missing = new HashSet<>();

    @BeforeAll
    static void bindItems() {
        for (var item : List.of(Items.DIAMOND_SWORD, Items.AIR)) {
            if (!item.builtInRegistryHolder().areComponentsBound()) {
                item.builtInRegistryHolder().bindComponents(DataComponentMap.EMPTY);
            }
        }
    }

    @Test
    void theDataPackMovedTheNumbers() {
        for (String registry : List.of("minecraft:enchantment", "minecraft:worldgen/biome", "minecraft:damage_type",
                "minecraft:wolf_variant", "minecraft:painting_variant", "minecraft:jukebox_song")) {
            String last = BEFORE.registries().get(registry).getLast();
            assertNotEquals(BEFORE.registries().get(registry).indexOf(last), names(registry).indexOf(last), registry);
        }
    }

    @Test
    void everythingAPacketRefersToKeepsItsName() {
        Recording recording = new Recording(BEFORE);

        assertEquals("minecraft:cactus", name(damage(recording, BEFORE, "minecraft:cactus").sourceType()));
        assertEquals("minecraft:snowy", variant(recording, BEFORE, EntityDataSerializers.WOLF_VARIANT,
                Registries.WOLF_VARIANT, "minecraft:snowy"));
        assertEquals("minecraft:wanderer", variant(recording, BEFORE, EntityDataSerializers.PAINTING_VARIANT,
                Registries.PAINTING_VARIANT, "minecraft:wanderer"));
        assertEquals(Map.of("minecraft:sharpness", 5, "minecraft:looting", 3),
                enchantments(recording, BEFORE, Map.of("minecraft:sharpness", 5, "minecraft:looting", 3)));
        assertEquals(Set.of(), missing);
    }

    /** Chunks, biome changes and jukeboxes carry plain integers that no codec looks at. */
    @Test
    void plainIntegersBecomeTheNumbersOfTheServer() {
        Recording recording = new Recording(BEFORE);

        assertEquals(List.of("minecraft:cherry_grove", "minecraft:plains"),
                chunkBiomes(recording, BEFORE, "minecraft:cherry_grove"));
        assertEquals(List.of("minecraft:cherry_grove", "minecraft:plains"),
                changedBiomes(recording, BEFORE, "minecraft:cherry_grove"));
        ClientboundLevelEventPacket song = song(recording, BEFORE, "minecraft:pigstep");
        assertEquals(LevelEvent.SOUND_PLAY_JUKEBOX_SONG, song.getType());
        assertEquals("minecraft:pigstep", names("minecraft:jukebox_song").get(song.getData()));
    }

    @Test
    void whatIsMissingIsLeftOutAndTheRestStays() {
        Recording recording = new Recording(WITH_GONE);

        assertEquals(Map.of("minecraft:sharpness", 5),
                enchantments(recording, WITH_GONE, Map.of("minecraft:sharpness", 5, "gone:zzz", 1)));
        assertEquals(Set.of(entry("minecraft:enchantment", "gone:zzz")), missing);

        ItemStack trimmed = item(recording, WITH_GONE, DataComponents.TRIM, new ArmorTrim(
                recording.entry(Registries.TRIM_MATERIAL, "minecraft:gold"),
                recording.entry(Registries.TRIM_PATTERN, "gone:zzz")));
        assertTrue(trimmed.is(Items.DIAMOND_SWORD));
        assertEquals(null, trimmed.get(DataComponents.TRIM));

        ClientboundSetTimePacket time = assertInstanceOf(ClientboundSetTimePacket.class,
                decode(WITH_GONE, recording.frame("set_time", out -> {
                    out.writeLong(100L);
                    VarInt.write(out, 1);
                    out.writeBytes(new byte[] {(byte) recording.number(Registries.WORLD_CLOCK, "gone:zzz")});
                    out.writeBytes(recording.clock());
                })));
        assertEquals(100L, time.gameTime());
        assertEquals(Map.of(), time.clockUpdates());
    }

    @Test
    void whereSomethingHasToBeShownItIsWhatMinecraftUses() {
        Recording recording = new Recording(WITH_GONE);

        assertEquals("minecraft:generic", name(damage(recording, WITH_GONE, "gone:zzz").sourceType()));
        assertEquals("minecraft:pale", variant(recording, WITH_GONE, EntityDataSerializers.WOLF_VARIANT,
                Registries.WOLF_VARIANT, "gone:zzz"));
        assertEquals("minecraft:kebab", variant(recording, WITH_GONE, EntityDataSerializers.PAINTING_VARIANT,
                Registries.PAINTING_VARIANT, "gone:zzz"));
        assertEquals(List.of("minecraft:plains", "minecraft:plains"), chunkBiomes(recording, WITH_GONE, "gone:zzz"));
        ClientboundLevelEventPacket song = song(recording, WITH_GONE, "gone:zzz");
        assertEquals(LevelEvent.SOUND_STOP_JUKEBOX_SONG, song.getType());
        assertEquals(Set.of("minecraft:damage_type", "minecraft:wolf_variant", "minecraft:painting_variant",
                        "minecraft:worldgen/biome", "minecraft:jukebox_song"),
                missing.stream().map(entry -> entry.registry().asString()).collect(Collectors.toSet()));
    }

    /** Text names the enchantments of an item it shows, and a name nobody knows cannot be decoded. */
    @Test
    void anItemInAMessageLosesOnlyWhatIsMissing() throws Exception {
        ClientboundSystemChatPacket chat = assertInstanceOf(
                ClientboundSystemChatPacket.class, decode(WITH_GONE, messageAboutASword()));

        assertEquals("look: [sword]", chat.content().getString());
        ItemStackTemplate sword = assertInstanceOf(HoverEvent.ShowItem.class,
                chat.content().getSiblings().getFirst().getStyle().getHoverEvent()).item();
        assertTrue(sword.is(Items.DIAMOND_SWORD));
        ItemEnchantments enchantments = sword.components().split().added().get(DataComponents.ENCHANTMENTS);
        assertEquals(Map.of("minecraft:sharpness", 5), enchantments.entrySet().stream()
                .collect(Collectors.toMap(level -> name(level.getKey()), level -> level.getIntValue())));
        assertEquals(null, sword.components().split().added().get(DataComponents.TRIM));
        assertEquals(Set.of(entry("minecraft:enchantment", "gone:zzz"), entry("minecraft:trim_pattern", "gone:zzz")),
                missing);
    }

    private static RawPacketFrame messageAboutASword() throws Exception {
        CompoundTag message = TagParser.parseCompoundFully("""
                {text:"look: ",extra:[{text:"[sword]",hover_event:{action:"show_item",id:"minecraft:diamond_sword",\
                components:{"minecraft:enchantments":{"minecraft:sharpness":5,"gone:zzz":1},\
                "minecraft:trim":{material:"minecraft:gold",pattern:"gone:zzz"}}}}]}""");
        return new Recording(WITH_GONE).frame("system_chat", out -> {
            ByteBufCodecs.TRUSTED_TAG.encode(out, message);
            out.writeBoolean(false);
        });
    }

    @Test
    void aPacketThatIsAllAboutSomethingMissingSaysSo() {
        Recording recording = new Recording(WITH_GONE);
        RawPacketFrame cursor = recording.frame("set_cursor_item", out -> recording.item(
                out, DataComponents.ENCHANTMENTS, recording.enchantments(Map.of("gone:zzz", 1))));

        assertThrows(MissingEntryException.class, () -> decode(WITH_GONE, cursor));
    }

    /** Damage is not mistaken for a missing entry. */
    @Test
    void aNumberTheRecordingNeverHadIsDamage() {
        RawPacketFrame frame = new Recording(BEFORE).frame("damage_event", out -> {
            VarInt.write(out, 1);
            VarInt.write(out, 5000);
        });

        assertThrows(IncompatibleAdapterException.class, () -> decode(BEFORE, frame));
    }

    @Test
    void anInspectionShowsTheRecordedName() throws Exception {
        Recording recording = new Recording(WITH_GONE);
        NmsPacketInspector inspector = new NmsPacketInspector(
                NmsPlayProtocol.clientbound(RecordedRegistries.named(SERVER, WITH_GONE)));

        for (RawPacketFrame frame : List.of(recording.damage("gone:zzz"), messageAboutASword())) {
            String packet = inspector.describe(frame).toString();
            assertTrue(packet.contains("gone:zzz"), packet);
        }
    }

    /** A new registry has to be decided on: shown as something else, or left out. */
    @Test
    void everyRegistryOfTheServerHasARule() {
        for (RegistryDataLoader.RegistryData<?> data : RegistryDataLoader.SYNCHRONIZED_REGISTRIES) {
            String registry = data.key().identifier().toString();
            String shown = StandIns.SHOWN.get(registry);
            assertTrue(shown != null ^ StandIns.LEFT_OUT.contains(registry), registry);
            if (shown != null) {
                assertTrue(names(registry).contains(shown), registry + " has no " + shown);
            }
        }
    }

    private static PayloadNumbers withGone() {
        Map<String, List<String>> registries = new TreeMap<>();
        BEFORE.registries().forEach((registry, names) -> {
            List<String> all = new ArrayList<>(List.of("gone:aaa"));
            all.addAll(names);
            all.add("gone:zzz");
            registries.put(registry, all);
        });
        return new PayloadNumbers(BEFORE.packets(), registries);
    }

    private static List<String> names(String registry) {
        return ServerNumbers.names(SERVER.registries()
                .filter(entry -> entry.key().identifier().toString().equals(registry))
                .findFirst().orElseThrow().value());
    }

    private static MissingEntry entry(String registry, String name) {
        return new MissingEntry(Key.key(registry), Key.key(name));
    }

    private static String name(Holder<?> holder) {
        return holder.unwrapKey().orElseThrow().identifier().toString();
    }

    private Packet<?> decode(PayloadNumbers numbers, RawPacketFrame frame) {
        return new NmsPacketDecoder(SERVER, RecordedRegistries.shown(SERVER, numbers, missing::add), numbers)
                .decode(frame);
    }

    private ClientboundDamageEventPacket damage(Recording recording, PayloadNumbers numbers, String type) {
        return assertInstanceOf(ClientboundDamageEventPacket.class, decode(numbers, recording.damage(type)));
    }

    private <T> String variant(Recording recording, PayloadNumbers numbers,
            EntityDataSerializer<Holder<T>> serializer, ResourceKey<Registry<T>> registry, String variant) {
        ClientboundSetEntityDataPacket data = assertInstanceOf(ClientboundSetEntityDataPacket.class,
                decode(numbers, recording.frame("set_entity_data", out -> {
                    VarInt.write(out, 7);
                    out.writeByte(WOLF);
                    VarInt.write(out, EntityDataSerializers.getSerializedId(serializer));
                    serializer.codec().encode(out, recording.entry(registry, variant));
                    out.writeByte(ClientboundSetEntityDataPacket.EOF_MARKER);
                })));
        return name((Holder<?>) data.packedItems().getFirst().value());
    }

    private Map<String, Integer> enchantments(Recording recording, PayloadNumbers numbers, Map<String, Integer> levels) {
        ItemEnchantments shown = item(recording, numbers, DataComponents.ENCHANTMENTS, recording.enchantments(levels))
                .get(DataComponents.ENCHANTMENTS);
        return shown.entrySet().stream().collect(Collectors.toMap(
                level -> name(level.getKey()), Map.Entry::getValue));
    }

    private <T> ItemStack item(Recording recording, PayloadNumbers numbers, DataComponentType<T> type, T value) {
        return assertInstanceOf(ClientboundSetPlayerInventoryPacket.class,
                decode(numbers, recording.frame("set_player_inventory", out -> {
                    VarInt.write(out, 0);
                    recording.item(out, type, value);
                }))).contents();
    }

    private ClientboundLevelEventPacket song(Recording recording, PayloadNumbers numbers, String song) {
        return assertInstanceOf(ClientboundLevelEventPacket.class,
                decode(numbers, recording.frame("level_event", out -> {
                    out.writeInt(LevelEvent.SOUND_PLAY_JUKEBOX_SONG);
                    out.writeLong(42L);
                    out.writeInt(recording.number(Registries.JUKEBOX_SONG, song));
                    out.writeBoolean(false);
                })));
    }

    /** The biomes of the first two cells of a chunk with one section. */
    private List<String> chunkBiomes(Recording recording, PayloadNumbers numbers, String biome) {
        ClientboundLevelChunkWithLightPacket chunk = assertInstanceOf(ClientboundLevelChunkWithLightPacket.class,
                decode(numbers, recording.frame("level_chunk_with_light", out -> {
                    out.writeInt(3);
                    out.writeInt(-4);
                    VarInt.write(out, 0);
                    FriendlyByteBuf section = new FriendlyByteBuf(Unpooled.buffer());
                    section.writeShort(0);
                    section.writeShort(0);
                    PalettedContainerFactory.create(SERVER).createForBlockStates().write(section, null, 0);
                    recording.biomes(section, biome);
                    out.writeByteArray(ByteBufUtil.getBytes(section));
                    VarInt.write(out, 0);
                    out.writeBytes(new byte[6]);
                })));
        FriendlyByteBuf section = PacketFixtures.sections(chunk);
        section.skipBytes(4);
        PalettedContainerFactory.create(SERVER).createForBlockStates().read(section);
        return read(section);
    }

    private List<String> changedBiomes(Recording recording, PayloadNumbers numbers, String biome) {
        ClientboundChunksBiomesPacket changed = assertInstanceOf(ClientboundChunksBiomesPacket.class,
                decode(numbers, recording.frame("chunks_biomes", out -> {
                    VarInt.write(out, 1);
                    out.writeLong(9L);
                    FriendlyByteBuf section = new FriendlyByteBuf(Unpooled.buffer());
                    recording.biomes(section, biome);
                    out.writeByteArray(ByteBufUtil.getBytes(section));
                })));
        return read(changed.chunkBiomeData().getFirst().getReadBuffer());
    }

    private static List<String> read(FriendlyByteBuf section) {
        PalettedContainer<Holder<Biome>> biomes = PalettedContainerFactory.create(SERVER).createForBiomes();
        biomes.read(section);
        assertEquals(0, section.readableBytes());
        return List.of(name(biomes.get(0, 0, 0)), name(biomes.get(1, 0, 0)));
    }

    /** Writes packets as the server did that made the recording. */
    private static final class Recording {

        private final PayloadNumbers numbers;
        private final RecordedRegistries registries;

        private Recording(PayloadNumbers numbers) {
            this.numbers = numbers;
            this.registries = RecordedRegistries.named(SERVER, numbers);
        }

        RawPacketFrame frame(String packet, Consumer<RegistryFriendlyByteBuf> body) {
            RegistryFriendlyByteBuf out = new RegistryFriendlyByteBuf(Unpooled.buffer(), registries);
            body.accept(out);
            return RawPacketFrame.untimed(
                    numbers.packets().indexOf("minecraft:" + packet), PacketPayload.copyOf(ByteBufUtil.getBytes(out)));
        }

        RawPacketFrame damage(String type) {
            return frame("damage_event", out -> {
                VarInt.write(out, 7);
                DamageType.STREAM_CODEC.encode(out, entry(Registries.DAMAGE_TYPE, type));
                VarInt.write(out, 0);
                VarInt.write(out, 0);
                out.writeBoolean(false);
            });
        }

        int number(ResourceKey<? extends Registry<?>> registry, String name) {
            return numbers.registries().get(registry.identifier().toString()).indexOf(name);
        }

        <T> Holder<T> entry(ResourceKey<Registry<T>> registry, String name) {
            return registries.lookupOrThrow(registry).asHolderIdMap().byIdOrThrow(number(registry, name));
        }

        ItemEnchantments enchantments(Map<String, Integer> levels) {
            ItemEnchantments.Mutable enchantments = new ItemEnchantments.Mutable(ItemEnchantments.EMPTY);
            levels.forEach((name, level) -> enchantments.set(this.<Enchantment>entry(Registries.ENCHANTMENT, name), level));
            return enchantments.toImmutable();
        }

        /** Written by hand: Paper encodes whole items only on a running server. */
        <T> void item(RegistryFriendlyByteBuf out, DataComponentType<T> type, T value) {
            VarInt.write(out, 1);
            VarInt.write(out, BuiltInRegistries.ITEM.getId(Items.DIAMOND_SWORD));
            VarInt.write(out, 1);
            VarInt.write(out, 0);
            VarInt.write(out, BuiltInRegistries.DATA_COMPONENT_TYPE.getId(type));
            type.streamCodec().encode(out, value);
        }

        void biomes(FriendlyByteBuf out, String biome) {
            PalettedContainer<Holder<Biome>> biomes = PalettedContainerFactory.create(registries).createForBiomes();
            biomes.set(0, 0, 0, entry(Registries.BIOME, biome));
            biomes.write(out, null, 0);
        }

        /** The state of a clock: its time, the fraction of a tick, and its speed. */
        byte[] clock() {
            RegistryFriendlyByteBuf out = new RegistryFriendlyByteBuf(Unpooled.buffer(), registries);
            ClockNetworkState.STREAM_CODEC.encode(
                    out, new ClockNetworkState(1L, 0F, 1F));
            return ByteBufUtil.getBytes(out);
        }
    }
}
