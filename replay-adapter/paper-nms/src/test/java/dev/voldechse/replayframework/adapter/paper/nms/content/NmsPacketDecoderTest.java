package dev.voldechse.replayframework.adapter.paper.nms.content;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.voldechse.replayframework.adapter.IncompatibleAdapterException;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.RawPacketFrame;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class NmsPacketDecoderTest {

    private static RecordedPackets recorded;
    private static NmsPacketDecoder decoder;

    @BeforeAll
    static void bootstrap() {
        recorded = new RecordedPackets();
        decoder = new NmsPacketDecoder(recorded.protocol());
    }

    @Test
    void refusesAPayloadThatIsNotThePacket() {
        RawPacketFrame chat = recorded.frame(new ClientboundSystemChatPacket(Component.literal("hello"), false));
        byte[] payload = chat.payload().toByteArray();
        byte[] longer = Arrays.copyOf(payload, payload.length + 1);
        byte[] shorter = Arrays.copyOf(payload, payload.length - 1);

        assertThrows(IncompatibleAdapterException.class, () -> decoder.decode(
                RawPacketFrame.untimed(chat.packetId(), PacketPayload.copyOf(longer))));
        assertThrows(IncompatibleAdapterException.class, () -> decoder.decode(
                RawPacketFrame.untimed(chat.packetId(), PacketPayload.copyOf(shorter))));
        assertThrows(IncompatibleAdapterException.class, () -> decoder.decode(
                RawPacketFrame.untimed(1_000_000, PacketPayload.copyOf(payload))));
    }

    /** Viewers, plugins and the inspector read at the same time, with one decoder and without a lock. */
    @Test
    void decodesOnManyThreadsAtOnce() throws Exception {
        List<RawPacketFrame> frames = new ArrayList<>();
        for (int id = 0; id < 500; id++) {
            frames.add(id % 2 == 0
                    ? recorded.frame(new ClientboundSystemChatPacket(Component.literal("line " + id), false))
                    : recorded.frame(new ClientboundAddEntityPacket(
                            id, new UUID(0L, id), id, 64, -id, 0, 0, EntityTypes.ZOMBIE, 0, Vec3.ZERO, 0)));
        }
        Callable<Integer> reader = () -> {
            int right = 0;
            for (int id = 0; id < frames.size(); id++) {
                Object packet = decoder.decode(frames.get(id));
                if (packet instanceof ClientboundSystemChatPacket chat
                        ? chat.content().getString().equals("line " + id)
                        : packet instanceof ClientboundAddEntityPacket entity && entity.getId() == id
                                && entity.getX() == id) {
                    right++;
                }
            }
            return right;
        };
        try (ExecutorService threads = Executors.newFixedThreadPool(8)) {
            for (Future<Integer> right : threads.invokeAll(java.util.Collections.nCopies(32, reader))) {
                assertEquals(frames.size(), right.get());
            }
        }
    }
}
