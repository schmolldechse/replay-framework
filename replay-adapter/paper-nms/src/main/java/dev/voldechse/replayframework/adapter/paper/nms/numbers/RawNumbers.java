package dev.voldechse.replayframework.adapter.paper.nms.numbers;

import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.manifest.PayloadNumbers;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import net.minecraft.core.Holder;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.VarInt;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.world.item.JukeboxSong;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.LevelEvent;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.PalettedContainerFactory;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * Turns the recorded numbers into those of this server in the packets that
 * carry them as plain integers, where decoding does not look at them: the
 * biomes of chunks, and the song a jukebox starts to play.
 */
final class RawNumbers {

    /** The blocks and fluids counted at the start of a chunk section. */
    private static final int SECTION_COUNTS = 2 * Short.BYTES;
    /** The side of a chunk section in biome cells. */
    private static final int CELLS = 4;
    private static final int MAX_BYTES = 2 << 20;

    private final RecordedRegistries recorded;
    private final RegistryAccess server;
    private final int chunk;
    private final int biomes;
    private final int event;

    RawNumbers(RecordedRegistries recorded, RegistryAccess server, PayloadNumbers numbers) {
        this.recorded = recorded;
        this.server = server;
        this.chunk = numbers.packets().indexOf("minecraft:level_chunk_with_light");
        this.biomes = numbers.packets().indexOf("minecraft:chunks_biomes");
        this.event = numbers.packets().indexOf("minecraft:level_event");
    }

    /** The frame with the numbers of this server; the same one when it has none of the recording. */
    RawPacketFrame translate(RawPacketFrame frame) {
        int id = frame.packetId();
        if (id == chunk && recorded.renumbers(Registries.BIOME)) {
            return rewrite(frame, this::chunk);
        }
        if (id == biomes && recorded.renumbers(Registries.BIOME)) {
            return rewrite(frame, this::chunkBiomes);
        }
        if (id == event && recorded.renumbers(Registries.JUKEBOX_SONG)) {
            return rewrite(frame, this::levelEvent);
        }
        return frame;
    }

    private interface Rewrite {
        void apply(FriendlyByteBuf in, FriendlyByteBuf out);
    }

    /** Applies the rewrite and copies what it leaves unread. */
    private static RawPacketFrame rewrite(RawPacketFrame frame, Rewrite rewrite) {
        ByteBuf in = Unpooled.wrappedBuffer(frame.payload().asReadOnlyBuffer());
        ByteBuf out = Unpooled.buffer(in.readableBytes() + 64);
        try {
            rewrite.apply(new FriendlyByteBuf(in), new FriendlyByteBuf(out));
            out.writeBytes(in);
            return new RawPacketFrame(frame.elapsedNanos(), frame.serverTick(), frame.sequence(), frame.packetId(),
                    PacketPayload.owning(ByteBufUtil.getBytes(out)));
        } finally {
            out.release();
        }
    }

    /** Position, heightmaps, then the sections as one byte array. */
    private void chunk(FriendlyByteBuf in, FriendlyByteBuf out) {
        in.skipBytes(2 * Integer.BYTES);
        for (int count = VarInt.read(in); count > 0; count--) {
            Heightmap.Types.STREAM_CODEC.decode(in);
            ByteBufCodecs.LONG_ARRAY.decode(in);
        }
        out.writeBytes(in, 0, in.readerIndex());
        PalettedContainerFactory source = PalettedContainerFactory.create(recorded);
        PalettedContainerFactory target = PalettedContainerFactory.create(server);
        section(in, out, (sections, written) -> {
            int start = sections.readerIndex();
            sections.skipBytes(SECTION_COUNTS);
            source.createForBlockStates().read(sections);
            written.writeBytes(sections, start, sections.readerIndex() - start);
            biomes(sections, written, source, target);
        });
    }

    /** Per chunk its position, then the biomes of its sections as one byte array. */
    private void chunkBiomes(FriendlyByteBuf in, FriendlyByteBuf out) {
        PalettedContainerFactory source = PalettedContainerFactory.create(recorded);
        PalettedContainerFactory target = PalettedContainerFactory.create(server);
        int chunks = VarInt.read(in);
        VarInt.write(out, chunks);
        for (int index = 0; index < chunks; index++) {
            out.writeLong(in.readLong());
            section(in, out, (sections, written) -> biomes(sections, written, source, target));
        }
    }

    /** Rewrites a byte array that holds one part per section. */
    private static void section(FriendlyByteBuf in, FriendlyByteBuf out, Rewrite part) {
        FriendlyByteBuf sections = new FriendlyByteBuf(Unpooled.wrappedBuffer(in.readByteArray(MAX_BYTES)));
        ByteBuf written = Unpooled.buffer(sections.readableBytes() + 64);
        try {
            while (sections.isReadable()) {
                part.apply(sections, new FriendlyByteBuf(written));
            }
            VarInt.write(out, written.readableBytes());
            out.writeBytes(written);
        } finally {
            written.release();
        }
    }

    private static void biomes(
            FriendlyByteBuf in, FriendlyByteBuf out, PalettedContainerFactory source, PalettedContainerFactory target) {
        PalettedContainer<Holder<Biome>> read = source.createForBiomes();
        read.read(in);
        PalettedContainer<Holder<Biome>> renumbered = target.createForBiomes();
        for (int x = 0; x < CELLS; x++) {
            for (int y = 0; y < CELLS; y++) {
                for (int z = 0; z < CELLS; z++) {
                    renumbered.set(x, y, z, read.get(x, y, z));
                }
            }
        }
        renumbered.write(out, null, 0);
    }

    /** The song is the data of its event. One this server lacks stops the music of the jukebox instead. */
    private void levelEvent(FriendlyByteBuf in, FriendlyByteBuf out) {
        int type = in.readInt();
        long position = in.readLong();
        int data = in.readInt();
        if (type == LevelEvent.SOUND_PLAY_JUKEBOX_SONG) {
            Holder<JukeboxSong> song = recorded.lookupOrThrow(Registries.JUKEBOX_SONG).asHolderIdMap().byIdOrThrow(data);
            recorded.takeNameOnly();
            type = song.isBound() ? type : LevelEvent.SOUND_STOP_JUKEBOX_SONG;
            data = song.isBound() ? server.lookupOrThrow(Registries.JUKEBOX_SONG).getId(song.value()) : 0;
        }
        out.writeInt(type);
        out.writeLong(position);
        out.writeInt(data);
    }
}
