package dev.voldechse.replayframework.adapter.paper.packet.clientbound;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.voldechse.replayframework.adapter.PacketDescriptor;
import org.junit.jupiter.api.Test;

class CaptureDispositionTest {

    @Test
    void controlAndUnsupportedDataAreDiscarded() {
        assertEquals(CaptureDisposition.DISCARD,
                definition(PacketClassification.control(), PacketDistribution.PLAYER_ONLY).captureDisposition());
        assertEquals(CaptureDisposition.DISCARD,
                definition(PacketClassification.unsupported(), PacketDistribution.PLAYER_ONLY).captureDisposition());
    }

    @Test
    void viewerLocalPacketsAreDiscardedWithoutRecipientStateOrPolicy() {
        assertEquals(CaptureDisposition.DISCARD,
                definition(
                        PacketClassification.stateful(PacketDescriptor.PlaybackScope.VIEWER_LOCAL),
                        PacketDistribution.PLAYER_ONLY).captureDisposition());
        assertEquals(CaptureDisposition.DISCARD,
                definition(
                        PacketClassification.ephemeral(PacketDescriptor.PlaybackScope.VIEWER_LOCAL),
                        PacketDistribution.PLAYER_ONLY).captureDisposition());
    }

    @Test
    void recipientStateIsCapturedOnlyForItsRecipient() {
        assertEquals(CaptureDisposition.RECIPIENT_STATE,
                definition(
                        PacketClassification.stateful(PacketDescriptor.PlaybackScope.VIEWER_LOCAL),
                        PacketDistribution.PLAYER_ONLY,
                        RecipientState.always()).captureDisposition());
    }

    @Test
    void configurableDataStaysSubjectToThePolicy() {
        assertEquals(CaptureDisposition.CONFIGURABLE,
                definition(
                        PacketClassification.configurable(PacketDescriptor.PlaybackScope.VIEWER_LOCAL),
                        PacketDistribution.PLAYER_ONLY).captureDisposition());
    }

    @Test
    void scenePacketsAreCaptured() {
        assertEquals(CaptureDisposition.SCENE,
                definition(
                        PacketClassification.stateful(PacketDescriptor.PlaybackScope.SAFE),
                        PacketDistribution.PLAYER_ONLY).captureDisposition());
        assertEquals(CaptureDisposition.SCENE,
                definition(
                        PacketClassification.ephemeral(PacketDescriptor.PlaybackScope.REWRITE_IDENTITIES),
                        PacketDistribution.BROADCAST).captureDisposition());
    }

    @Test
    void viewLocalDistributionIsDiscardedFromPlayerConnections() {
        assertEquals(CaptureDisposition.DISCARD,
                definition(
                        PacketClassification.stateful(PacketDescriptor.PlaybackScope.SAFE),
                        PacketDistribution.VIEW_LOCAL).captureDisposition());
    }

    private static ClientboundPacketDefinition<Object> definition(
            PacketClassification classification, PacketDistribution distribution) {
        return definition(classification, distribution, RecipientState.none());
    }

    private static ClientboundPacketDefinition<Object> definition(
            PacketClassification classification,
            PacketDistribution distribution,
            RecipientState recipientState) {
        return new ClientboundPacketDefinition<>(
                7, "minecraft:test", classification) {
            @Override
            public PacketDistribution distribution() {
                return distribution;
            }

            @Override
            public RecipientState recipientState() {
                return recipientState;
            }

            @Override
            public PacketDelivery packetDelivery() {
                return PacketDelivery.unique(CaptureAudience.SHARED_STATE);
            }
        };
    }
}
