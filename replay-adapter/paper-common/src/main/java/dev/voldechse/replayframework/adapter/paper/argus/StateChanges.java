package dev.voldechse.replayframework.adapter.paper.argus;

import dev.voldechse.replayframework.api.recording.BlockPosition;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * What the server changed since the last tick, collected from any thread and
 * handed to the watches once per tick on the server thread.
 */
final class StateChanges {

    private final Queue<StateChange> pending = new ConcurrentLinkedQueue<>();

    void add(StateChange change) {
        pending.add(Objects.requireNonNull(change, "change"));
    }

    /** Takes everything collected so far. */
    Drained drain() {
        Set<Object> owners = new HashSet<>();
        Map<String, Set<BlockPosition>> blocks = new HashMap<>();
        for (StateChange change = pending.poll(); change != null; change = pending.poll()) {
            switch (change) {
                case StateChange.Owner owner -> owners.add(owner.owner());
                case StateChange.Block block ->
                        blocks.computeIfAbsent(block.world(), ignored -> new HashSet<>()).add(block.position());
            }
        }
        return new Drained(owners, blocks);
    }

    /** The changes of one tick. */
    record Drained(Set<Object> owners, Map<String, Set<BlockPosition>> blocks) {

        static final Drained NONE = new Drained(Set.of(), Map.of());

        /** Whether the server changed this object. */
        boolean changed(Object owner) {
            return owners.contains(owner);
        }
    }
}
