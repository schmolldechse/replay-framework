package dev.voldechse.replayframework.adapter.paper.capture;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.CaptureAudience;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketClassification;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketDelivery;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketDistribution;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.RecipientState;
import org.junit.jupiter.api.Test;

class CaptureDecisionTest {

    @Test
    void discardedPacketsAreNotPublishedButKeepTheirContextRead() {
        PaperCaptureBridge.CaptureDecision decision = PaperCaptureBridge.decide(
                definition(PacketClassification.control(), PacketDistribution.PLAYER_ONLY), new Object());

        assertFalse(decision.publishes());
        assertFalse(decision.recipientState());
    }

    @Test
    void recipientStateIsPublishedOnlyWhenItsPredicateMatches() {
        ClientboundPacketDefinition<?> always = definition(
                PacketClassification.stateful(PacketDescriptor.PlaybackScope.VIEWER_LOCAL),
                PacketDistribution.PLAYER_ONLY,
                RecipientState.always());
        ClientboundPacketDefinition<?> never = definition(
                PacketClassification.stateful(PacketDescriptor.PlaybackScope.VIEWER_LOCAL),
                PacketDistribution.PLAYER_ONLY,
                RecipientState.when(String.class, ignored -> false));

        assertTrue(PaperCaptureBridge.decide(always, new Object()).publishes());
        assertTrue(PaperCaptureBridge.decide(always, new Object()).recipientState());
        assertFalse(PaperCaptureBridge.decide(never, "message").publishes());
        assertFalse(PaperCaptureBridge.decide(never, "message").recipientState());
    }

    @Test
    void configurableViewerLocalDataUsesTheRecipientStateTrack() {
        PaperCaptureBridge.CaptureDecision decision = PaperCaptureBridge.decide(
                definition(
                        PacketClassification.configurable(PacketDescriptor.PlaybackScope.VIEWER_LOCAL),
                        PacketDistribution.PLAYER_ONLY),
                new Object());

        assertTrue(decision.publishes());
        assertTrue(decision.recipientState());
    }

    @Test
    void scenePacketsArePublishedWithoutRecipientState() {
        PaperCaptureBridge.CaptureDecision decision = PaperCaptureBridge.decide(
                definition(
                        PacketClassification.ephemeral(PacketDescriptor.PlaybackScope.SAFE),
                        PacketDistribution.BROADCAST),
                new Object());

        assertTrue(decision.publishes());
        assertFalse(decision.recipientState());
    }

    private static ClientboundPacketDefinition<Object> definition(
            PacketClassification classification, PacketDistribution distribution) {
        return definition(classification, distribution, RecipientState.none());
    }

    private static ClientboundPacketDefinition<Object> definition(
            PacketClassification classification,
            PacketDistribution distribution,
            RecipientState recipientState) {
        return new ClientboundPacketDefinition<>(7, "minecraft:test", classification) {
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
