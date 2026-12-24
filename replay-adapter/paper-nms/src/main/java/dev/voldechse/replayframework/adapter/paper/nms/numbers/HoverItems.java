package dev.voldechse.replayframework.adapter.paper.nms.numbers;

import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.manifest.PayloadNumbers;
import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.RegistryOps;

/**
 * Chat messages that show an item when the pointer is on them. Text names the
 * parts of such an item instead of numbering them, and a message with a name
 * this server does not know cannot be decoded. It is shown with what is known
 * of the item: the codecs of Minecraft say what remains without that name.
 */
final class HoverItems {

    private static final Set<String> MESSAGES = Set.of("minecraft:system_chat", "minecraft:disguised_chat");
    private static final String HOVER = "hover_event";

    private HoverItems() {
    }

    /** The message with items of this server only, empty when the packet is no message. */
    static Optional<RawPacketFrame> known(RawPacketFrame frame, PayloadNumbers numbers, HolderLookup.Provider server) {
        if (!MESSAGES.contains(numbers.packets().get(frame.packetId()))) {
            return Optional.empty();
        }
        ByteBuf in = Unpooled.wrappedBuffer(frame.payload().asReadOnlyBuffer());
        ByteBuf out = Unpooled.buffer(in.readableBytes());
        try {
            Tag message = ByteBufCodecs.TRUSTED_TAG.decode(in);
            reduce(message, server.createSerializationContext(NbtOps.INSTANCE));
            ByteBufCodecs.TRUSTED_TAG.encode(out, message);
            out.writeBytes(in);
            return Optional.of(new RawPacketFrame(
                    frame.elapsedNanos(), frame.serverTick(), frame.sequence(), frame.packetId(),
                    PacketPayload.owning(ByteBufUtil.getBytes(out))));
        } finally {
            out.release();
        }
    }

    private static void reduce(Tag tag, RegistryOps<Tag> server) {
        switch (tag) {
            case CompoundTag compound -> {
                Tag hover = compound.remove(HOVER);
                compound.keySet().forEach(key -> reduce(compound.get(key), server));
                if (hover != null) {
                    HoverEvent.CODEC.parse(server, hover).resultOrPartial()
                            .flatMap(known -> HoverEvent.CODEC.encodeStart(server, known).result())
                            .ifPresent(known -> compound.put(HOVER, known));
                }
            }
            case ListTag list -> list.forEach(part -> reduce(part, server));
            default -> { }
        }
    }
}
