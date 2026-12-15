package dev.voldechse.replayframework.api.recording;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.key.Key;
import org.junit.jupiter.api.Test;

class CapturePolicyTest {

    private static final UUID ALEX = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID STEVE = UUID.fromString("00000000-0000-0000-0000-000000000002");

    @Test
    void defaultsArePrivateStateWithPublicChatOnlyAndNoAnnouncements() {
        CapturePolicy policy = CapturePolicy.builder().build();

        assertTrue(policy.includeChat());
        assertTrue(policy.chatFilter().test("hello"));
        assertEquals(CapturePolicy.defaultChatVisibility(), policy.chatVisibility());
        assertEquals(CapturePolicy.PrivateEffectRoute.STATE, policy.privateEffects());
        assertEquals(CapturePolicy.PrivateChatRoute.STATE, policy.privateChat());
        assertFalse(policy.includePublicAnnouncements());
        assertTrue(policy.allowedCustomPayloadKeys().isEmpty());
        assertTrue(policy.excludedPacketCategories().isEmpty());
    }

    @Test
    void defaultVisibilityAcceptsCovertBroadcastsThenCallerChosenRules() {
        var visibility = CapturePolicy.defaultChatVisibility();

        assertTrue(visibility.test(chat(false, true, false)));
        assertTrue(visibility.test(chat(false, false, true)));
        assertFalse(visibility.test(chat(false, false, false)));
        assertFalse(visibility.test(chat(true, true, true)));
    }

    @Test
    void builderKeepsItsIndependentPolicyOptions() {
        CapturePolicy policy = CapturePolicy.builder()
                .includeChat(false)
                .chatFilter("allowed"::equals)
                .chatVisibility(ignored -> false)
                .allowCustomPayload(Key.key("plugin:marker"))
                .excludePacketCategory(CapturePolicy.PacketCategory.EPHEMERAL)
                .privateEffects(CapturePolicy.PrivateEffectRoute.SCENE)
                .privateChat(CapturePolicy.PrivateChatRoute.DROP)
                .includePublicAnnouncements(true)
                .build();

        assertFalse(policy.includeChat());
        assertTrue(policy.chatFilter().test("allowed"));
        assertFalse(policy.chatFilter().test("other"));
        assertFalse(policy.chatVisibility().test(chat(false, true, false)));
        assertTrue(policy.allowedCustomPayloadKeys().contains(Key.key("plugin:marker")));
        assertEquals(Set.of(CapturePolicy.PacketCategory.EPHEMERAL),
                policy.excludedPacketCategories());
        assertEquals(CapturePolicy.PrivateEffectRoute.SCENE, policy.privateEffects());
        assertEquals(CapturePolicy.PrivateChatRoute.DROP, policy.privateChat());
        assertTrue(policy.includePublicAnnouncements());
    }

    private static ChatContext chat(boolean vanillaPrivate, boolean allOnline, boolean intrinsic) {
        return new ChatContext(
                Optional.of(ALEX),
                Optional.of("Alex"),
                ChatKind.PLAYER,
                "hello",
                "minecraft:chat",
                Set.of(ALEX, STEVE),
                2,
                allOnline,
                vanillaPrivate,
                intrinsic);
    }
}
