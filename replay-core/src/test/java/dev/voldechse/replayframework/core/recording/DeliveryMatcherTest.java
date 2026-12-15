package dev.voldechse.replayframework.core.recording;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.CaptureAnchor;
import dev.voldechse.replayframework.adapter.CaptureContext;
import dev.voldechse.replayframework.adapter.CaptureDelivery;
import dev.voldechse.replayframework.adapter.CaptureSubject;
import dev.voldechse.replayframework.api.recording.BlockPosition;
import dev.voldechse.replayframework.core.capture.CapturedPacket;
import dev.voldechse.replayframework.format.PacketPhase;
import dev.voldechse.replayframework.format.track.TrackSubject;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.kyori.adventure.key.Key;
import org.junit.jupiter.api.Test;

class DeliveryMatcherTest {
    private static final UUID ALEX = UUID.randomUUID();
    private static final UUID STEVE = UUID.randomUUID();
    private static final Key OVERWORLD = Key.key("minecraft:overworld");

    private final DeliveryMatcher matcher = new DeliveryMatcher();

    @Test
    void keepsOneSceneEventThatSeveralRecipientsReceived() {
        assertTrue(matcher.record(copy(20L, ALEX, "boom")));
        assertFalse(matcher.record(copy(20L, STEVE, "boom")));
    }

    @Test
    void keepsAsManySceneEventsAsOneRecipientReceived() {
        assertTrue(matcher.record(copy(20L, ALEX, "note")));
        assertTrue(matcher.record(copy(20L, ALEX, "note")));
        assertFalse(matcher.record(copy(20L, STEVE, "note")));
        assertFalse(matcher.record(copy(20L, STEVE, "note")));
        assertTrue(matcher.record(copy(20L, STEVE, "note")));
    }

    @Test
    void mergesASceneCopyCapturedOneTickLater() {
        assertTrue(matcher.record(copy(20L, ALEX, "boom")));
        assertFalse(matcher.record(copy(21L, STEVE, "boom")));
    }

    @Test
    void closesASceneEventAfterTheFollowingTick() {
        assertTrue(matcher.record(copy(20L, ALEX, "boom")));
        assertTrue(matcher.record(copy(22L, STEVE, "boom")));
        assertEquals(1, matcher.openEvents());
    }

    @Test
    void separatesEventsByIdentityPacketAndWorld() {
        assertTrue(matcher.record(copy(20L, ALEX, "boom")));
        assertTrue(matcher.record(copy(20L, STEVE, "bang")));
        assertTrue(matcher.record(packet(20L, 9, OVERWORLD, STEVE, Optional.of("boom"), false, false)));
        assertTrue(matcher.record(packet(20L, 7, Key.key("minecraft:the_nether"),
                STEVE, Optional.of("boom"), false, false)));
    }

    @Test
    void mergesWorldWideSceneCopiesOfRecipientsInDifferentWorlds() {
        CaptureContext overworld = sceneContext(OVERWORLD, ALEX, Optional.of("advancement"), true);
        CaptureContext nether = sceneContext(Key.key("minecraft:the_nether"), STEVE,
                Optional.of("advancement"), true);

        assertTrue(matcher.record(new CapturedPacket(
                0L, 20L, 0, PacketPhase.PLAY, 7, new byte[] {1}, overworld)));
        assertFalse(matcher.record(new CapturedPacket(
                0L, 20L, 1, PacketPhase.PLAY, 7, new byte[] {1}, nether)));
    }

    @Test
    void recordsEveryPacketWithoutDeliveryOrRecipientOrIdentity() {
        for (int repeat = 0; repeat < 3; repeat++) {
            assertTrue(matcher.record(packet(
                    20L, 7, OVERWORLD, ALEX, Optional.empty(), false, false)));
            assertTrue(matcher.record(packet(
                    20L, 7, OVERWORLD, ALEX, Optional.empty(), false, true)));
            CaptureContext hook = new CaptureContext(
                    Optional.empty(),
                    Optional.of(OVERWORLD),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty())
                    .withDelivery(CaptureDelivery.publicScene("hook"));
            assertTrue(matcher.record(new CapturedPacket(
                    0L, 20L, 0, PacketPhase.PLAY, 7, new byte[] {1}, hook)));
        }
        assertEquals(0, matcher.openEvents());
    }

    @Test
    void neverMatchesRecipientStateTracks() {
        CaptureSubject subject = new CaptureSubject(TrackSubject.player(ALEX), "Alex");
        CaptureContext context = new CaptureContext(
                Optional.empty(),
                Optional.of(OVERWORLD),
                Optional.empty(),
                Optional.empty(),
                Optional.empty())
                .routedTo(dev.voldechse.replayframework.adapter.TrackRoute.subject(subject))
                .withDelivery(CaptureDelivery.privateRecipient(
                        subject,
                        Optional.of("whisper"),
                        Optional.of(new CaptureAnchor(OVERWORLD, new BlockPosition(1, 2, 3)))));
        CapturedPacket packet = new CapturedPacket(
                0L, 20L, 0, PacketPhase.PLAY, 7, new byte[] {1}, context);

        assertTrue(matcher.record(packet));
        assertTrue(matcher.record(packet));
        assertEquals(0, matcher.openEvents());
    }

    @Test
    void listIdentitiesCompareByValue() {
        assertTrue(matcher.record(copy(20L, ALEX, List.of(1, "explosion"))));
        assertFalse(matcher.record(copy(20L, STEVE, List.of(1, "explosion"))));
    }

    private static CapturedPacket copy(long tick, UUID recipient, Object identity) {
        return packet(tick, 7, OVERWORLD, recipient, Optional.of(identity), false, false);
    }

    private static CapturedPacket packet(
            long tick,
            int packetId,
            Key world,
            UUID recipient,
            Optional<Object> identity,
            boolean worldWide,
            boolean hook) {
        CaptureContext context;
        if (hook) {
            context = new CaptureContext(
                    Optional.empty(),
                    Optional.of(world),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty())
                    .withDelivery(CaptureDelivery.publicScene("hook"));
        } else if (identity.isEmpty()) {
            CaptureContext base = new CaptureContext(
                    Optional.empty(),
                    Optional.of(world),
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty());
            context = recipient == null ? base : base.withDelivery(
                    CaptureDelivery.sharedState(
                            new CaptureSubject(TrackSubject.player(recipient), "player"), Optional.empty()));
        } else {
            context = sceneContext(world, recipient, identity, worldWide);
        }
        return new CapturedPacket(0L, tick, 0, PacketPhase.PLAY, packetId, new byte[] {1}, context);
    }

    private static CaptureContext sceneContext(
            Key world, UUID recipient, Optional<Object> identity, boolean worldWide) {
        CaptureSubject subject = new CaptureSubject(TrackSubject.player(recipient), "player");
        CaptureContext context = new CaptureContext(
                Optional.empty(),
                Optional.of(world),
                Optional.empty(),
                Optional.empty(),
                Optional.empty())
                .withDelivery(CaptureDelivery.publicScene(subject, identity));
        return worldWide ? context.asWorldWide() : context;
    }
}
