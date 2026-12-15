package dev.voldechse.replayframework.adapter.paper.capture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.CaptureAnchor;
import dev.voldechse.replayframework.adapter.CaptureChat;
import dev.voldechse.replayframework.adapter.CaptureContext;
import dev.voldechse.replayframework.adapter.CaptureDelivery;
import dev.voldechse.replayframework.adapter.PacketDisposition;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.CaptureAudience;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.CaptureContexts;
import dev.voldechse.replayframework.api.recording.BlockPosition;
import dev.voldechse.replayframework.api.recording.ChatKind;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.key.Key;
import org.junit.jupiter.api.Test;

class DeliveryAggregatorTest {

    private static final int PACKET_ID = 7;
    private static final UUID ALEX = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID STEVE = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final UUID BOB = UUID.fromString("00000000-0000-0000-0000-000000000003");
    private static final Key OVERWORLD = Key.key("minecraft:overworld");
    private static final Key NETHER = Key.key("minecraft:the_nether");
    private static final BlockPosition EFFECT_POSITION = new BlockPosition(10, 64, -2);
    private static final CaptureAnchor ALEX_ANCHOR =
            new CaptureAnchor(OVERWORLD, new BlockPosition(1, 64, 1));
    private static final CaptureAnchor STEVE_ANCHOR =
            new CaptureAnchor(OVERWORLD, new BlockPosition(2, 64, 2));

    private final Set<UUID> online = new HashSet<>(Set.of(ALEX, STEVE));
    private final Map<UUID, CaptureAnchor> anchors = new HashMap<>(
            Map.of(ALEX, ALEX_ANCHOR, STEVE, STEVE_ANCHOR));
    private final DeliveryAggregator aggregator = new DeliveryAggregator(
            () -> Set.copyOf(online),
            id -> Optional.ofNullable(anchors.get(id)));

    @Test
    void hookAuthorityReplacesPendingEarCopiesWithOnePublicScenePacket() {
        List<DeliveryAggregator.PreparedPacket> ears = capture(
                effectContext(OVERWORLD),
                ALEX,
                "Alex",
                CaptureAudience.SERVER_AUTHORITY,
                Optional.of("sound-event"),
                20L);

        assertTrue(ears.isEmpty());
        assertEquals(1, aggregator.openEvents());
        List<DeliveryAggregator.PreparedPacket> lateEar = capture(
                effectContext(OVERWORLD),
                STEVE,
                "Steve",
                CaptureAudience.SERVER_AUTHORITY,
                Optional.of("sound-event"),
                21L);
        assertTrue(lateEar.isEmpty());

        List<DeliveryAggregator.PreparedPacket> authority = aggregator.captureAuthority(
                PACKET_ID,
                new byte[] {1},
                effectContext(OVERWORLD),
                CaptureAudience.SERVER_AUTHORITY,
                Optional.of("sound-event"),
                21L);

        assertEquals(1, authority.size());
        assertEquals(CaptureDelivery.Kind.PUBLIC_SCENE,
                authority.getFirst().context().delivery().orElseThrow().kind());
        assertEquals(Optional.of("sound-event"),
                authority.getFirst().context().delivery().orElseThrow().identity());
        assertEquals(0, aggregator.openEvents());
        assertTrue(aggregator.flush(22L).isEmpty());
    }

    @Test
    void hookBeforeEarCopiesSuppressesLateEarCopiesForTheAuthorityWindow() {
        List<DeliveryAggregator.PreparedPacket> authority = aggregator.captureAuthority(
                PACKET_ID,
                new byte[] {1},
                effectContext(OVERWORLD),
                CaptureAudience.SERVER_AUTHORITY,
                Optional.of("sound-event"),
                20L);
        assertEquals(1, authority.size());

        assertTrue(capture(effectContext(OVERWORLD), ALEX, "Alex",
                CaptureAudience.SERVER_AUTHORITY, Optional.of("sound-event"), 20L).isEmpty());
        assertTrue(capture(effectContext(OVERWORLD), STEVE, "Steve",
                CaptureAudience.SERVER_AUTHORITY, Optional.of("sound-event"), 21L).isEmpty());
        // The connection tap can see the copy several ticks after the hook
        // ran on the server thread while a connection is busy sending chunks.
        assertTrue(capture(effectContext(OVERWORLD), ALEX, "Alex",
                CaptureAudience.SERVER_AUTHORITY, Optional.of("sound-event"), 22L).isEmpty());
        assertTrue(capture(effectContext(OVERWORLD), STEVE, "Steve",
                CaptureAudience.SERVER_AUTHORITY, Optional.of("sound-event"), 25L).isEmpty());
        assertTrue(aggregator.flush(26L).isEmpty());

        assertTrue(capture(effectContext(OVERWORLD), ALEX, "Alex",
                CaptureAudience.SERVER_AUTHORITY, Optional.of("sound-event"), 26L).isEmpty());
        List<DeliveryAggregator.PreparedPacket> later = aggregator.flush(28L);
        assertEquals(1, later.size());
        assertEquals(CaptureDelivery.Kind.PRIVATE_RECIPIENT,
                later.getFirst().context().delivery().orElseThrow().kind());
    }

    @Test
    void unconfirmedServerAuthorityEarCopiesExpireAsPrivateRecipientCopies() {
        assertTrue(capture(effectContext(OVERWORLD), ALEX, "Alex",
                CaptureAudience.SERVER_AUTHORITY, Optional.of("sound-event"), 20L).isEmpty());
        assertTrue(capture(effectContext(OVERWORLD), STEVE, "Steve",
                CaptureAudience.SERVER_AUTHORITY, Optional.of("sound-event"), 21L).isEmpty());

        assertTrue(aggregator.flush(21L).isEmpty());
        assertEquals(1, aggregator.openEvents());

        List<DeliveryAggregator.PreparedPacket> expired = aggregator.flush(22L);
        assertEquals(2, expired.size());
        assertEquals(0, aggregator.openEvents());
        assertEquals(CaptureDelivery.Kind.PRIVATE_RECIPIENT,
                expired.get(0).context().delivery().orElseThrow().kind());
        assertEquals(Optional.of(ALEX_ANCHOR),
                expired.get(0).context().delivery().orElseThrow().anchor());
        assertEquals(Optional.of(STEVE_ANCHOR),
                expired.get(1).context().delivery().orElseThrow().anchor());
    }

    @Test
    void checkpointFlushResolvesPendingCopiesImmediately() {
        assertTrue(capture(effectContext(OVERWORLD), ALEX, "Alex",
                CaptureAudience.SERVER_AUTHORITY, Optional.of("sound-event"), 20L).isEmpty());
        assertEquals(1, aggregator.openEvents());

        List<DeliveryAggregator.PreparedPacket> flushed = aggregator.flushAll(20L);

        assertEquals(1, flushed.size());
        assertEquals(CaptureDelivery.Kind.PRIVATE_RECIPIENT,
                flushed.getFirst().context().delivery().orElseThrow().kind());
        assertEquals(0, aggregator.openEvents());
    }

    @Test
    void inherentWorldEventsArePublicForEveryRecipientCopy() {
        List<DeliveryAggregator.PreparedPacket> prepared = capture(
                effectContext(OVERWORLD),
                ALEX,
                "Alex",
                CaptureAudience.EAR_WORLD_INHERENT,
                Optional.of("boom"),
                20L);

        assertEquals(1, prepared.size());
        CaptureDelivery delivery = prepared.getFirst().context().delivery().orElseThrow();
        assertEquals(CaptureDelivery.Kind.PUBLIC_SCENE, delivery.kind());
        assertEquals(ALEX,
                delivery.recipient().orElseThrow().subject().id());
        assertEquals(0, aggregator.openEvents());
    }

    @Test
    void multiRecipientWorldEventsBecomePublicSceneOnlyWithTwoRecipients() {
        CaptureContext single = effectContext(OVERWORLD);
        assertTrue(capture(single, ALEX, "Alex",
                CaptureAudience.EAR_WORLD_MULTI_RECIPIENT, Optional.of("particles"), 20L).isEmpty());
        List<DeliveryAggregator.PreparedPacket> privateFallback = aggregator.flush(22L);
        assertEquals(1, privateFallback.size());
        assertEquals(CaptureDelivery.Kind.PRIVATE_RECIPIENT,
                privateFallback.getFirst().context().delivery().orElseThrow().kind());

        assertTrue(capture(effectContext(OVERWORLD), ALEX, "Alex",
                CaptureAudience.EAR_WORLD_MULTI_RECIPIENT, Optional.of("sparkle"), 30L).isEmpty());
        assertTrue(capture(effectContext(OVERWORLD), STEVE, "Steve",
                CaptureAudience.EAR_WORLD_MULTI_RECIPIENT, Optional.of("sparkle"), 30L).isEmpty());
        List<DeliveryAggregator.PreparedPacket> publicCopies = aggregator.flush(32L);
        assertEquals(2, publicCopies.size());
        for (DeliveryAggregator.PreparedPacket copy : publicCopies) {
            assertEquals(CaptureDelivery.Kind.PUBLIC_SCENE,
                    copy.context().delivery().orElseThrow().kind());
            assertTrue(copy.context().delivery().orElseThrow().recipient().isPresent());
        }
    }

    @Test
    void chatCoverageUsesOnlineRosterAtTheSendingWindow() {
        capture(chatContext(OVERWORLD, "hello", false, false), ALEX, "Alex",
                CaptureAudience.CHAT, Optional.of("chat"), 20L);
        capture(chatContext(OVERWORLD, "hello", false, false), STEVE, "Steve",
                CaptureAudience.CHAT, Optional.of("chat"), 20L);
        List<DeliveryAggregator.PreparedPacket> allOnline = aggregator.flush(22L);

        assertEquals(2, allOnline.size());
        CaptureDelivery delivery = allOnline.getFirst().context().delivery().orElseThrow();
        assertEquals(CaptureDelivery.Kind.CHAT, delivery.kind());
        assertEquals(Set.of(ALEX, STEVE), delivery.chat().orElseThrow().recipients());
        assertEquals(2, delivery.chat().orElseThrow().onlinePlayers());
        assertTrue(delivery.chat().orElseThrow().allOnlineRecipients());
        assertEquals(Optional.of(ALEX_ANCHOR), delivery.anchor());
        assertEquals(ChatKind.PLAYER, delivery.chat().orElseThrow().kind());
    }

    @Test
    void chatToASubsetOfOnlinePlayersIsNotCovered() {
        online.add(BOB);
        capture(chatContext(OVERWORLD, "staff", false, false), ALEX, "Alex",
                CaptureAudience.CHAT, Optional.of("staff-chat"), 20L);
        List<DeliveryAggregator.PreparedPacket> subset = aggregator.flush(22L);

        assertEquals(1, subset.size());
        var chat = subset.getFirst().context().delivery().orElseThrow().chat().orElseThrow();
        assertEquals(Set.of(ALEX), chat.recipients());
        assertEquals(3, chat.onlinePlayers());
        assertFalse(chat.allOnlineRecipients());
        assertFalse(chat.vanillaPrivateType());
        assertFalse(chat.intrinsicVanillaBroadcast());
    }

    @Test
    void chatPreservesPrivateTypesAndIntrinsicBroadcastsAcrossWorlds() {
        CaptureContext overworld = chatContext(OVERWORLD, "hello", true, true);
        CaptureContext nether = chatContext(NETHER, "hello", true, true);
        capture(overworld, ALEX, "Alex", CaptureAudience.CHAT, Optional.of("intrinsic"), 20L);
        capture(nether, STEVE, "Steve", CaptureAudience.CHAT, Optional.of("intrinsic"), 20L);
        List<DeliveryAggregator.PreparedPacket> broadcast = aggregator.flush(22L);

        assertEquals(2, broadcast.size());
        var chat = broadcast.getFirst().context().delivery().orElseThrow().chat().orElseThrow();
        assertEquals(Set.of(ALEX, STEVE), chat.recipients());
        assertTrue(chat.intrinsicVanillaBroadcast());
        assertTrue(chat.vanillaPrivateType());
    }

    @Test
    void announcementsAndTitlesReportFullOnlineCoverage() {
        online.add(BOB);
        capture(announcementContext(OVERWORLD), ALEX, "Alex",
                CaptureAudience.ANNOUNCEMENT, Optional.of("title"), 20L);
        List<DeliveryAggregator.PreparedPacket> partial = aggregator.flush(22L);
        assertEquals(1, partial.size());
        CaptureDelivery partialDelivery = partial.getFirst().context().delivery().orElseThrow();
        assertEquals(CaptureDelivery.Kind.ANNOUNCEMENT, partialDelivery.kind());
        assertFalse(partialDelivery.allOnlineRecipients());
        assertEquals(3, partialDelivery.onlinePlayers());

        online.remove(BOB);
        capture(announcementContext(OVERWORLD), ALEX, "Alex",
                CaptureAudience.ANNOUNCEMENT, Optional.of("title-two"), 30L);
        capture(announcementContext(OVERWORLD), STEVE, "Steve",
                CaptureAudience.ANNOUNCEMENT, Optional.of("title-two"), 30L);
        List<DeliveryAggregator.PreparedPacket> full = aggregator.flush(32L);
        assertEquals(2, full.size());
        CaptureDelivery fullDelivery = full.getFirst().context().delivery().orElseThrow();
        assertTrue(fullDelivery.allOnlineRecipients());
        assertEquals(Set.of(ALEX, STEVE), fullDelivery.recipients());
    }

    @Test
    void immediateAudiencesCarryTheirDeliveryFacts() {
        List<DeliveryAggregator.PreparedPacket> shared = capture(
                effectContext(OVERWORLD),
                ALEX,
                "Alex",
                CaptureAudience.SHARED_STATE,
                Optional.of("state"),
                20L);
        assertEquals(CaptureDelivery.Kind.SHARED_STATE,
                shared.getFirst().context().delivery().orElseThrow().kind());

        List<DeliveryAggregator.PreparedPacket> privateEffect = capture(
                effectContext(OVERWORLD),
                ALEX,
                "Alex",
                CaptureAudience.RECIPIENT_EFFECT,
                Optional.of("private"),
                20L);
        CaptureDelivery privateDelivery = privateEffect.getFirst().context().delivery().orElseThrow();
        assertEquals(CaptureDelivery.Kind.PRIVATE_RECIPIENT, privateDelivery.kind());
        assertEquals(Optional.of(ALEX_ANCHOR), privateDelivery.anchor());

        List<DeliveryAggregator.PreparedPacket> sceneOnly = capture(
                effectContext(OVERWORLD),
                ALEX,
                "Alex",
                CaptureAudience.DELIVERED_BY_SCENE,
                Optional.of("scene"),
                20L);
        assertTrue(sceneOnly.isEmpty());
    }

    @Test
    void clearDropsPendingEvents() {
        capture(effectContext(OVERWORLD), ALEX, "Alex",
                CaptureAudience.SERVER_AUTHORITY, Optional.of("sound-event"), 20L);
        assertEquals(1, aggregator.openEvents());

        aggregator.clear();

        assertEquals(0, aggregator.openEvents());
        assertTrue(aggregator.flush(22L).isEmpty());
    }

    private List<DeliveryAggregator.PreparedPacket> capture(
            CaptureContext context,
            UUID recipient,
            String name,
            CaptureAudience audience,
            Optional<Object> identity,
            long tick) {
        return aggregator.capturePlayerCopy(
                PACKET_ID,
                new byte[] {1},
                context,
                recipient,
                name,
                audience,
                identity,
                tick);
    }

    private static CaptureContext effectContext(Key world) {
        return new CaptureContext(
                PacketDisposition.EPHEMERAL,
                Optional.of(world),
                Optional.of(EFFECT_POSITION),
                Optional.empty(),
                Optional.empty());
    }

    private static CaptureContext chatContext(
            Key world, String text, boolean vanillaPrivate, boolean intrinsic) {
        CaptureContext base = new CaptureContext(
                PacketDisposition.CONFIGURABLE,
                Optional.of(world),
                Optional.empty(),
                Optional.of(text),
                Optional.empty())
                .asWorldWide();
        return CaptureContexts.withChat(base, text, new CaptureChat(
                ChatKind.PLAYER,
                Optional.of(ALEX),
                Optional.of("Alex"),
                "minecraft:chat",
                vanillaPrivate,
                intrinsic));
    }

    private static CaptureContext announcementContext(Key world) {
        return new CaptureContext(
                PacketDisposition.CONFIGURABLE,
                Optional.of(world),
                Optional.empty(),
                Optional.empty(),
                Optional.empty())
                .asWorldWide();
    }
}
