package dev.voldechse.replayframework.api.playback;

import dev.voldechse.replayframework.api.ReplayDefaults;
import dev.voldechse.replayframework.api.recording.RecordingOptions;
import dev.voldechse.replayframework.api.recording.ReplayBudget;
import dev.voldechse.replayframework.api.playback.PlaybackBufferOptions;
import dev.voldechse.replayframework.api.id.ReplayId;
import java.lang.reflect.Proxy;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlaybackRequestObserverPlacementTest {

    private static final ReplayDefaults DEFAULTS = new ReplayDefaults(
            ReplayBudget.builder().maxSegmentBytes(64L).build(),
            RecordingOptions.defaults(),
            PlaybackBufferOptions.builder().build());

    @Test
    void preservesExplicitAutomaticPlacement() {
        World world = proxy(World.class);
        Player viewer = proxy(Player.class);
        ObserverPlacement placement = ObserverPlacement.automatic(world);

        PlaybackRequest request = PlaybackRequest.builder(DEFAULTS)
                .replay(ReplayId.random())
                .viewer(viewer)
                .observerPlacement(placement)
                .build();

        assertSame(placement, request.observerPlacement().orElseThrow());
    }

    @Test
    void takesItsBufferOptionsFromTheDefaultsAndPlacesAutomatically() {
        PlaybackRequest request = PlaybackRequest.builder(DEFAULTS)
                .replay(ReplayId.random())
                .viewer(proxy(Player.class))
                .build();

        assertSame(DEFAULTS.playbackBufferOptions(), request.bufferOptions());
        assertTrue(request.observerPlacement().isEmpty());
    }

    @SuppressWarnings("unchecked")
    private static <T> T proxy(Class<T> type) {
        return (T) Proxy.newProxyInstance(
                type.getClassLoader(),
                new Class<?>[] {type},
                (instance, method, arguments) -> {
                    if (method.getReturnType() == boolean.class) {
                        return false;
                    }
                    if (method.getReturnType().isPrimitive()) {
                        return 0;
                    }
                    return null;
                });
    }
}
