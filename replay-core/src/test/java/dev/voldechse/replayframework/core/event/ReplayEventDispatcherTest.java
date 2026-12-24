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
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ReplayEventDispatcherTest {

    @Test
    void listenerFailureDoesNotPreventAnotherListenerFromReceivingTheEvent() {
        ReplayEventDispatcher dispatcher = new ReplayEventDispatcher(Runnable::run, ignored -> {});
        List<ReplayEventPublisher.ReplayEvent> received = new ArrayList<>();
        ReplayEventPublisher.Subscription failing = dispatcher.subscribe(TestPlugin.enabled(), event -> {
            throw new IllegalStateException("listener failure");
        });
        ReplayEventPublisher.Subscription observing = dispatcher.subscribe(TestPlugin.enabled(), received::add);

        dispatcher.publish(new ReplayEventPublisher.ReplayDeleted(ReplayId.random(), Instant.now()));

        assertEquals(1, received.size());
        failing.close();
        observing.close();
        dispatcher.close();
    }

    @Test
    void aListenerReceivesTheEventsOneAfterTheOtherAndInOrder() throws InterruptedException {
        ReplayEventDispatcher dispatcher = new ReplayEventDispatcher(Thread::startVirtualThread, ignored -> {});
        List<ReplayEventPublisher.ReplayEvent> published = Stream.generate(ReplayEventDispatcherTest::event)
                .limit(200)
                .toList();
        List<ReplayEventPublisher.ReplayEvent> received = Collections.synchronizedList(new ArrayList<>());
        AtomicInteger listening = new AtomicInteger();
        AtomicBoolean overlapped = new AtomicBoolean();
        CountDownLatch done = new CountDownLatch(published.size());
        dispatcher.subscribe(TestPlugin.enabled(), event -> {
            overlapped.compareAndSet(false, listening.incrementAndGet() > 1);
            // The first ones take longest, so without an order the later ones would overtake them.
            LockSupport.parkNanos(Math.max(0, 20 - received.size()) * 100_000L);
            received.add(event);
            listening.decrementAndGet();
            done.countDown();
        });

        published.forEach(dispatcher::publish);

        assertTrue(done.await(10, TimeUnit.SECONDS));
        assertEquals(published, received);
        assertFalse(overlapped.get(), "two events at the same time");
    }

    @Test
    void aListenerThatHangsDoesNotHoldUpAnother() throws InterruptedException {
        ReplayEventDispatcher dispatcher = new ReplayEventDispatcher(Thread::startVirtualThread, ignored -> {});
        CountDownLatch released = new CountDownLatch(1);
        CountDownLatch received = new CountDownLatch(2);
        dispatcher.subscribe(TestPlugin.enabled(), event -> {
            try {
                released.await();
            } catch (InterruptedException ended) {
                Thread.currentThread().interrupt();
            }
        });
        dispatcher.subscribe(TestPlugin.enabled(), event -> received.countDown());

        dispatcher.publish(event());
        dispatcher.publish(event());

        assertTrue(received.await(10, TimeUnit.SECONDS));
        released.countDown();
    }

    @Test
    void anErrorInAListenerDoesNotEndItsSubscription() throws InterruptedException {
        ReplayEventDispatcher dispatcher = new ReplayEventDispatcher(Thread::startVirtualThread, ignored -> {});
        CountDownLatch received = new CountDownLatch(2);
        dispatcher.subscribe(TestPlugin.enabled(), event -> {
            received.countDown();
            throw new NoClassDefFoundError("a plugin without its library");
        });

        dispatcher.publish(event());
        dispatcher.publish(event());

        assertTrue(received.await(10, TimeUnit.SECONDS));
    }

    private static ReplayEventPublisher.ReplayEvent event() {
        return new ReplayEventPublisher.ReplayDeleted(ReplayId.random(), Instant.now());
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
