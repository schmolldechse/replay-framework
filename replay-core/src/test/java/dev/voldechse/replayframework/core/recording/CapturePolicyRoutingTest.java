package dev.voldechse.replayframework.core.recording;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.CaptureAnchor;
import dev.voldechse.replayframework.adapter.CaptureContext;
import dev.voldechse.replayframework.adapter.CaptureDelivery;
import dev.voldechse.replayframework.adapter.CaptureSubject;
import dev.voldechse.replayframework.adapter.PacketDisposition;
import dev.voldechse.replayframework.adapter.TrackRoute;
import dev.voldechse.replayframework.api.recording.BlockPosition;
import dev.voldechse.replayframework.api.recording.CapturePolicy;
import dev.voldechse.replayframework.api.recording.ChatContext;
import dev.voldechse.replayframework.api.recording.ChatKind;
import dev.voldechse.replayframework.api.recording.CuboidRegion;
import dev.voldechse.replayframework.api.recording.RecordingScope;
import dev.voldechse.replayframework.core.capture.CapturedPacket;
import dev.voldechse.replayframework.format.PacketPhase;
import dev.voldechse.replayframework.format.track.TrackSubject;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.key.Key;
import org.junit.jupiter.api.Test;

class CapturePolicyRoutingTest {

    private static final UUID ALEX = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID STEVE = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final Key OVERWORLD = Key.key("minecraft:overworld");
    private static final Key NETHER = Key.key("minecraft:the_nether");
    private static final CaptureSubject ALEX_SUBJECT =
            new CaptureSubject(TrackSubject.player(ALEX), "Alex");
    private static final CaptureSubject STEVE_SUBJECT =
            new CaptureSubject(TrackSubject.player(STEVE), "Steve");
    private static final BlockPosition EVENT_POSITION = new BlockPosition(10, 64, 10);
    private static final CaptureAnchor ALEX_ANCHOR =
            new CaptureAnchor(OVERWORLD, new BlockPosition(1, 64, 1));
    private static final RecordingScope REGION = RecordingScope.builder()
            .addWorld(OVERWORLD)
            .addRegion(new CuboidRegion(
                    OVERWORLD, new BlockPosition(0, 60, 0), new BlockPosition(63, 100, 63)))
            .build();

    @Test
    void privateEffectsDefaultToTheRecipientsStateTrackAtItsAnchor() {
        ResolvedRecordingScope scope = scope(
                CapturePolicy.builder().build(), Set.of(ALEX), context -> true);
        CaptureContext effect = effectContext(CaptureDelivery.privateRecipient(
                ALEX_SUBJECT, Optional.of("note"), Optional.of(ALEX_ANCHOR)));

        CapturedPacket resolved = scope.resolve(packet(effect)).orElseThrow();

        assertInstanceOf(TrackRoute.Subject.class, resolved.context().route());
        assertEquals(TrackRoute.subject(ALEX_SUBJECT), resolved.context().route());
        assertEquals(Optional.of(OVERWORLD), resolved.context().world());
        assertEquals(Optional.of(ALEX_ANCHOR.position()), resolved.context().position());
        assertEquals(Optional.of(ALEX_SUBJECT), resolved.context().delivery().orElseThrow().recipient());
    }

    @Test
    void privateEffectsDefaultStateDropsNonParticipants() {
        ResolvedRecordingScope scope = scope(
                CapturePolicy.builder().build(), Set.of(ALEX), context -> true);
        CaptureContext effect = effectContext(CaptureDelivery.privateRecipient(
                STEVE_SUBJECT, Optional.of("note"), Optional.of(ALEX_ANCHOR)));

        assertTrue(scope.resolve(packet(effect)).isEmpty());
    }

    @Test
    void privateEffectsUseRecipientAnchorForRegionScopeWhenParticipantsAreEmpty() {
        ResolvedRecordingScope scope = scope(
                CapturePolicy.builder().build(), Set.of(), context ->
                        RecordingRuntimeModule.acceptsScope(REGION, context));
        CaptureContext inside = effectContext(CaptureDelivery.privateRecipient(
                ALEX_SUBJECT, Optional.of("note"), Optional.of(ALEX_ANCHOR)));
        CaptureContext outside = effectContext(CaptureDelivery.privateRecipient(
                ALEX_SUBJECT,
                Optional.of("note"),
                Optional.of(new CaptureAnchor(OVERWORLD, new BlockPosition(200, 64, 10)))));

        assertTrue(scope.resolve(packet(inside)).isPresent());
        assertTrue(scope.resolve(packet(outside)).isEmpty());
    }

    @Test
    void privateEffectsCanBeDroppedOrExplicitlyPromotedToScene() {
        CaptureContext effect = effectContext(CaptureDelivery.privateRecipient(
                ALEX_SUBJECT, Optional.of("note"), Optional.of(ALEX_ANCHOR)));

        ResolvedRecordingScope dropped = scope(
                CapturePolicy.builder()
                        .privateEffects(CapturePolicy.PrivateEffectRoute.DROP)
                        .build(),
                Set.of(ALEX),
                context -> true);
        assertTrue(dropped.resolve(packet(effect)).isEmpty());

        ResolvedRecordingScope scene = scope(
                CapturePolicy.builder()
                        .privateEffects(CapturePolicy.PrivateEffectRoute.SCENE)
                        .build(),
                Set.of(ALEX),
                context -> true);
        CapturedPacket resolved = scene.resolve(packet(effect)).orElseThrow();
        assertEquals(TrackRoute.SCENE, resolved.context().route());
        assertEquals(Optional.of(EVENT_POSITION), resolved.context().position());
    }

    @Test
    void channelChatDeliveredToASubsetIsPrivateByDefault() {
        ChatContext subset = chat("minecraft:chat", Set.of(ALEX, STEVE), 3, false, false, false);
        ResolvedRecordingScope scope = scope(
                CapturePolicy.builder().build(), Set.of(), context -> true);

        CapturedPacket resolved = scope.resolve(packet(chatContext(subset, ALEX_SUBJECT))).orElseThrow();

        assertInstanceOf(TrackRoute.Subject.class, resolved.context().route());
        assertEquals(Optional.of(ALEX_ANCHOR.position()), resolved.context().position());
    }

    @Test
    void chatCoverageAndIntrinsicBroadcastsMakePublicSceneContent() {
        ResolvedRecordingScope scope = scope(
                CapturePolicy.builder().build(), Set.of(), context -> true);
        ChatContext allOnline = chat("minecraft:chat", Set.of(ALEX, STEVE), 2, true, false, false);
        ChatContext intrinsic = chat("direct", Set.of(ALEX), 3, false, false, true);

        CapturedPacket covered = scope.resolve(packet(chatContext(allOnline, ALEX_SUBJECT))).orElseThrow();
        CapturedPacket broadcast = scope.resolve(packet(chatContext(intrinsic, ALEX_SUBJECT))).orElseThrow();

        assertEquals(TrackRoute.WORLD_WIDE, covered.context().route());
        assertEquals(TrackRoute.WORLD_WIDE, broadcast.context().route());
        assertTrue(covered.context().worldWide());
    }

    @Test
    void vanillaPrivateTypesAreNeverPublicEvenWithPermissiveVisibility() {
        CapturePolicy policy = CapturePolicy.builder()
                .chatVisibility(ignored -> true)
                .build();
        ResolvedRecordingScope scope = scope(policy, Set.of(), context -> true);
        ChatContext whisper = chat("direct", Set.of(ALEX, STEVE), 2, true, true, false);

        CapturedPacket resolved = scope.resolve(packet(chatContext(whisper, ALEX_SUBJECT))).orElseThrow();

        assertInstanceOf(TrackRoute.Subject.class, resolved.context().route());
    }

    @Test
    void privateChatCanBeDroppedButNeverPromotedToScene() {
        ChatContext subset = chat("minecraft:chat", Set.of(ALEX), 2, false, false, false);
        ResolvedRecordingScope dropped = scope(
                CapturePolicy.builder()
                        .privateChat(CapturePolicy.PrivateChatRoute.DROP)
                        .build(),
                Set.of(),
                context -> true);
        assertTrue(dropped.resolve(packet(chatContext(subset, ALEX_SUBJECT))).isEmpty());

        ResolvedRecordingScope state = scope(
                CapturePolicy.builder()
                        .privateChat(CapturePolicy.PrivateChatRoute.STATE)
                        .build(),
                Set.of(),
                context -> true);
        CapturedPacket resolved = state.resolve(packet(chatContext(subset, ALEX_SUBJECT))).orElseThrow();
        assertInstanceOf(TrackRoute.Subject.class, resolved.context().route());
    }

    @Test
    void includeChatAndChatFilterApplyBeforeVisibility() {
        ChatContext publicChat = chat(
                "minecraft:chat", Set.of(ALEX, STEVE), 2, true, false, false);
        CaptureContext context = chatContext(publicChat, ALEX_SUBJECT);

        ResolvedRecordingScope excluded = scope(
                CapturePolicy.builder().includeChat(false).build(), Set.of(), c -> true);
        assertTrue(excluded.resolve(packet(context)).isEmpty());

        ResolvedRecordingScope filtered = scope(
                CapturePolicy.builder().chatFilter(text -> false).build(), Set.of(), c -> true);
        assertTrue(filtered.resolve(packet(context)).isEmpty());

        ResolvedRecordingScope noFacts = scope(
                CapturePolicy.builder().build(), Set.of(), c -> true);
        CaptureContext bare = new CaptureContext(
                Optional.of(PacketDisposition.CONFIGURABLE),
                Optional.of(OVERWORLD),
                Optional.empty(),
                Optional.of("hello"),
                Optional.empty());
        assertTrue(noFacts.resolve(packet(bare)).isEmpty());
    }

    @Test
    void announcementsRequireOptInAndFullOnlineCoverage() {
        CaptureContext title = announcementContext(ALEX_SUBJECT, Set.of(ALEX, STEVE), 2, true);
        CaptureContext partial = announcementContext(ALEX_SUBJECT, Set.of(ALEX), 2, false);

        ResolvedRecordingScope off = scope(
                CapturePolicy.builder().build(), Set.of(), c -> true);
        assertTrue(off.resolve(packet(title)).isEmpty());

        ResolvedRecordingScope on = scope(
                CapturePolicy.builder().includePublicAnnouncements(true).build(),
                Set.of(), c -> true);
        CapturedPacket resolved = on.resolve(packet(title)).orElseThrow();
        assertEquals(TrackRoute.WORLD_WIDE, resolved.context().route());
        assertTrue(on.resolve(packet(partial)).isEmpty());

        ResolvedRecordingScope categoryExcluded = scope(
                CapturePolicy.builder()
                        .includePublicAnnouncements(true)
                        .excludePacketCategory(CapturePolicy.PacketCategory.CONFIGURABLE)
                        .build(),
                Set.of(), c -> true);
        assertTrue(categoryExcluded.resolve(packet(title)).isEmpty());
    }

    @Test
    void recipientStateAndCustomPayloadPoliciesRemainIntact() {
        CaptureSubject subject = ALEX_SUBJECT;
        CaptureContext health = new CaptureContext(
                PacketDisposition.STATEFUL,
                Optional.of(OVERWORLD),
                Optional.of(EVENT_POSITION),
                Optional.empty(),
                Optional.empty())
                .withSubject(subject)
                .withDelivery(CaptureDelivery.recipientState(subject));
        ResolvedRecordingScope restrictive = scope(
                CapturePolicy.builder()
                        .privateEffects(CapturePolicy.PrivateEffectRoute.DROP)
                        .build(),
                Set.of(STEVE),
                context -> true);
        assertTrue(restrictive.resolve(packet(health)).isPresent());

        CaptureContext payload = new CaptureContext(
                PacketDisposition.CONFIGURABLE,
                Optional.of(OVERWORLD),
                Optional.of(EVENT_POSITION),
                Optional.empty(),
                Optional.of(Key.key("plugin:marker")))
                .withSubject(subject)
                .withDelivery(CaptureDelivery.recipientState(subject));
        ResolvedRecordingScope closed = scope(
                CapturePolicy.builder().build(), Set.of(), context -> true);
        assertTrue(closed.resolve(packet(payload)).isEmpty());
        ResolvedRecordingScope allowed = scope(
                CapturePolicy.builder()
                        .allowCustomPayload(Key.key("plugin:marker"))
                        .build(),
                Set.of(), context -> true);
        assertTrue(allowed.resolve(packet(payload)).isPresent());
    }

    private static ResolvedRecordingScope scope(
            CapturePolicy policy, Set<UUID> participants, ResolvedRecordingScope.Membership membership) {
        return new ResolvedRecordingScope(
                RecordingScope.builder().build(),
                0L,
                Set.of(),
                List.of(),
                policy,
                participants,
                membership);
    }

    private static CaptureContext effectContext(CaptureDelivery delivery) {
        return new CaptureContext(
                PacketDisposition.EPHEMERAL,
                Optional.of(OVERWORLD),
                Optional.of(EVENT_POSITION),
                Optional.empty(),
                Optional.empty())
                .withDelivery(delivery);
    }

    private static CaptureContext chatContext(ChatContext chat, CaptureSubject recipient) {
        CaptureDelivery delivery = CaptureDelivery.chat(
                recipient, "chat-event", chat, Optional.of(ALEX_ANCHOR));
        return new CaptureContext(
                PacketDisposition.CONFIGURABLE,
                Optional.of(OVERWORLD),
                Optional.empty(),
                Optional.of(chat.text()),
                Optional.empty())
                .asWorldWide()
                .withDelivery(delivery);
    }

    private static CaptureContext announcementContext(
            CaptureSubject recipient,
            Set<UUID> recipients,
            int onlinePlayers,
            boolean allOnline) {
        CaptureDelivery delivery = CaptureDelivery.announcement(
                recipient, "title-event", recipients, onlinePlayers, allOnline, false);
        return new CaptureContext(
                PacketDisposition.CONFIGURABLE,
                Optional.of(OVERWORLD),
                Optional.empty(),
                Optional.empty(),
                Optional.empty())
                .asWorldWide()
                .withDelivery(delivery);
    }

    private static ChatContext chat(
            String type,
            Set<UUID> recipients,
            int onlinePlayers,
            boolean allOnline,
            boolean vanillaPrivate,
            boolean intrinsic) {
        return new ChatContext(
                Optional.of(ALEX),
                Optional.of("Alex"),
                ChatKind.PLAYER,
                "hello",
                type,
                recipients,
                onlinePlayers,
                allOnline,
                vanillaPrivate,
                intrinsic);
    }

    private static CapturedPacket packet(CaptureContext context) {
        return new CapturedPacket(0L, 20L, 0, PacketPhase.PLAY, 7, new byte[] {1}, context);
    }
}
