package dev.voldechse.replayframework.database.postgresql.lease;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.replay.ReplayNotFoundException;
import dev.voldechse.replayframework.core.port.LeaseRepository.LeaseAcquire;
import dev.voldechse.replayframework.core.port.LeaseRepository.LeaseAlreadyHeldException;
import dev.voldechse.replayframework.core.port.LeaseRepository.LeaseNotActiveException;
import dev.voldechse.replayframework.core.port.LeaseRepository.LeaseRenew;
import dev.voldechse.replayframework.core.port.LeaseRepository.LeaseRow;
import dev.voldechse.replayframework.database.postgresql.PersistenceTest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;

/** The lease by which one server says that it records a replay. */
class RecordingLeaseTest extends PersistenceTest {

    private static final UUID MINE = new UUID(0, 1);
    private static final UUID THEIRS = new UUID(0, 2);

    @Test
    void oneServerHoldsALeaseUntilItExpires() {
        ReplayId id = create("Recorded", Document.empty());
        LeaseRow lease = acquire(id, MINE, CREATED);
        assertEquals(new LeaseRow(id, MINE, CREATED, CREATED, CREATED.plusSeconds(30)), lease);
        assertThrows(LeaseAlreadyHeldException.class, () -> acquire(id, THEIRS, CREATED.plusSeconds(29)));

        assertTrue(renew(id, MINE, CREATED.plusSeconds(20)));
        assertFalse(renew(id, THEIRS, CREATED.plusSeconds(21)), "only the owner renews");
        assertThrows(LeaseAlreadyHeldException.class, () -> acquire(id, THEIRS, CREATED.plusSeconds(49)));
        assertFalse(renew(id, MINE, CREATED.plusSeconds(50)), "too late");
        assertEquals(List.of(), leases.findExpired(CREATED.plusSeconds(49)));
        assertEquals(List.of(id), leases.findExpired(CREATED.plusSeconds(50)).stream()
                .map(LeaseRow::replayId).toList());

        assertEquals(THEIRS, acquire(id, THEIRS, CREATED.plusSeconds(50)).runtimeInstanceId());
        assertFalse(leases.release(id, MINE), "only the owner releases");
        assertTrue(leases.release(id, THEIRS));
        assertFalse(leases.release(id, THEIRS));
    }

    @Test
    void onlyARecordingHasALease() {
        assertThrows(ReplayNotFoundException.class, () -> acquire(ReplayId.random(), MINE, CREATED));
        ReplayId id = available("Finished", Document.empty());
        assertThrows(LeaseNotActiveException.class, () -> acquire(id, MINE, CREATED));
    }

    @Test
    void serversThatAskTogetherGetOneLease() throws Exception {
        for (int round = 0; round < 10; round++) {
            ReplayId id = create("Raced", Document.empty());
            List<Callable<LeaseRow>> servers = new ArrayList<>();
            for (int server = 0; server < 4; server++) {
                UUID instance = new UUID(1, server);
                servers.add(() -> acquire(id, instance, CREATED));
            }
            int won = 0;
            try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
                for (Future<LeaseRow> server : executor.invokeAll(servers)) {
                    try {
                        server.get();
                        won++;
                    } catch (ExecutionException refused) {
                        assertEquals(LeaseAlreadyHeldException.class, refused.getCause().getClass());
                    }
                }
            }
            assertEquals(1, won);
        }
    }

    @Test
    void aLeaseGoesWithItsReplay() {
        ReplayId id = create("Deleted", Document.empty());
        acquire(id, MINE, CREATED);
        database.execute("update replay_framework.replay set status = 'DELETING'");

        replays.delete(id);

        assertEquals(List.of(), leases.findExpired(CREATED.plusSeconds(1_000)));
    }

    private LeaseRow acquire(ReplayId id, UUID server, Instant at) {
        return leases.acquire(new LeaseAcquire(id, server, at, at, at.plusSeconds(30)));
    }

    private boolean renew(ReplayId id, UUID server, Instant at) {
        return leases.renew(new LeaseRenew(id, server, at, at.plusSeconds(30)));
    }
}
