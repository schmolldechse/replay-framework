package dev.voldechse.replayframework.adapter.paper.packet.clientbound;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.IncompatibleAdapterException;
import dev.voldechse.replayframework.adapter.codec.PacketCodec;
import dev.voldechse.replayframework.adapter.packet.PacketDescriptor.PlaybackScope;
import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.packet.PacketDisposition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.capture.CaptureDisposition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.capture.PacketDistribution;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.rewrite.PacketRewriteResult;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.PacketPhase;
import dev.voldechse.replayframework.format.RawPacketFrame;
import java.util.List;
import org.junit.jupiter.api.Test;

/** What the rows of a packet table mean. */
class SimplePacketDefinitionTest {

    /** Playback must not look into packets that belong to the recorded client or connection. */
    private static final PacketCodec<Object> UNTOUCHED = new PacketCodec<>() {
        @Override
        public Object decode(RawPacketFrame frame) {
            throw new AssertionError("decoded");
        }

        @Override
        public EncodedPacket encode(Object packet) {
            throw new AssertionError("encoded");
        }
    };

    @Test
    void connectionPacketsAreNeitherRecordedNorReplayed() {
        for (SimplePacketDefinition<Object> row : List.of(
                SimplePacketDefinition.<Object>discarded("keep_alive"),
                SimplePacketDefinition.<Object>discardedByView("chunk_batch_start"))) {
            assertEquals(PacketDisposition.CONTROL, row.classification().disposition());
            assertEquals(CaptureDisposition.DISCARD, row.captureDisposition());
            assertThrows(IncompatibleAdapterException.class, () -> played(row));
        }
        assertEquals(PacketDistribution.VIEW_LOCAL, SimplePacketDefinition.discardedByView("any").distribution());
    }

    @Test
    void whatConcernsOnlyTheReceivingClientIsDroppedUndecoded() {
        for (SimplePacketDefinition<Object> row : List.of(
                SimplePacketDefinition.<Object>viewerState("set_camera"),
                SimplePacketDefinition.<Object>viewerStateByView("set_chunk_cache_center"),
                SimplePacketDefinition.<Object>viewerEvent("open_book"))) {
            assertEquals(CaptureDisposition.DISCARD, row.captureDisposition());
            assertEquals(PacketRewriteResult.Decision.DROP_LOCAL, played(row).decision());
        }
        assertEquals(PacketDisposition.EPHEMERAL,
                SimplePacketDefinition.viewerEvent("any").classification().disposition());
        assertEquals(PacketDistribution.VIEW_LOCAL, SimplePacketDefinition.viewerStateByView("any").distribution());
    }

    @Test
    void theStateOfARecipientIsRecordedButNotShownToTheViewer() {
        SimplePacketDefinition<Object> health = SimplePacketDefinition.recipientState("set_health");

        assertEquals(CaptureDisposition.RECIPIENT_STATE, health.captureDisposition());
        assertEquals(PacketRewriteResult.Decision.DROP_LOCAL, played(health).decision());
    }

    @Test
    void configurablePacketsAreLeftToTheCapturePolicy() {
        SimplePacketDefinition<Object> payload = SimplePacketDefinition.configurable("custom_payload");

        assertEquals(CaptureDisposition.CONFIGURABLE, payload.captureDisposition());
        assertEquals(PlaybackScope.SAFE, payload.classification().playbackScope());
        assertTrue(payload.recipientCopies().declared());
        assertFalse(payload.recipientCopies().fromServer());
    }

    private static PacketRewriteResult played(SimplePacketDefinition<Object> row) {
        PacketClassification policy = row.classification();
        PacketDescriptor descriptor = new PacketDescriptor(
                row.typeName(),
                PacketPhase.PLAY,
                PacketDescriptor.Direction.CLIENTBOUND,
                7,
                policy.disposition(),
                row.captureDisposition().captures(),
                policy.replayable(),
                policy.checkpointRelevant(),
                "test/" + row.typeName(),
                policy.playbackScope());
        return row.handlePlayback(
                RawPacketFrame.untimed(7, PacketPayload.copyOf(new byte[] {1})), descriptor, UNTOUCHED, new Object());
    }
}
