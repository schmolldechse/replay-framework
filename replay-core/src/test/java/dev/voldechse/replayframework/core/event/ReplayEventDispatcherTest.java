package dev.voldechse.replayframework.core.event;

import static org.junit.jupiter.api.Assertions.assertThrows;
import java.time.Instant;
import java.util.UUID;
import org.bukkit.plugin.Plugin;
import java.util.concurrent.atomic.AtomicBoolean;
import dev.voldechse.replayframework.core.TestPlugin;
import dev.voldechse.replayframework.api.event.ReplayEventPublisher;
import dev.voldechse.replayframework.api.id.RecordingSessionId;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class ReplayEventDispatcherTest {

    @Test
    void listenerFailureDoesNotPreventAnotherListenerFromReceivingTheEvent() {
        ReplayEventDispatcher dispatcher = new ReplayEventDispatcher(Runnable::run, ignored -> {});
        List<ReplayEventPublisher.ReplayEvent> received = new ArrayList<>();
        ReplayEventPublisher.Subscription failing = dispatcher.subscribe(TestPlugin.enabled(), event -> {
            throw new IllegalStateException("listener failure");
        });
        ReplayEventPublisher.Subscription observing = dispatcher.subscribe(TestPlugin.enabled(), received::add);

        dispatcher.recordingStatusChanged(
                RecordingSessionId.random(),
                ReplayId.random(),
                RecordingStatus.INITIALIZING,
                RecordingStatus.RECORDING);

        assertEquals(1, received.size());
        failing.close();
        observing.close();
        dispatcher.close();
    }

    @Test
    void deliversWhileTheOwnerDisablesAndStopsAfterwards() {
        ReplayEventDispatcher dispatcher = new ReplayEventDispatcher(Runnable::run, ignored -> {});
        AtomicBoolean enabled = new AtomicBoolean(true);
        Plugin owner = TestPlugin.create("game", enabled);
        List<ReplayEventPublisher.ReplayEvent> received = new ArrayList<>();
        dispatcher.subscribe(owner, received::add);
        ReplayEventPublisher.RecordingStatusChanged event = new ReplayEventPublisher.RecordingStatusChanged(
                new RecordingSessionId(UUID.randomUUID()), new ReplayId(UUID.randomUUID()),
                RecordingStatus.RECORDING, RecordingStatus.FINALIZING, Instant.now());

        enabled.set(false);
        dispatcher.retire(owner);
        dispatcher.publish(event);
        dispatcher.purge();
        dispatcher.publish(event);

        assertEquals(List.of(event), received);
        assertThrows(IllegalStateException.class, () -> dispatcher.subscribe(owner, received::add));
    }
}
