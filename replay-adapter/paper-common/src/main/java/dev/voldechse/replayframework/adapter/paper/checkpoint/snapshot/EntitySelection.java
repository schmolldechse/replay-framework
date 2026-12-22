package dev.voldechse.replayframework.adapter.paper.checkpoint.snapshot;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Closes a checkpoint entity selection over vehicles, passengers and leashes.
 *
 * <p>A passenger or leash holder just outside the selected chunks still has
 * to be spawned for the client to restore the binding. The closure follows
 * both directions: a selected vehicle includes its passengers, a selected
 * passenger includes its vehicle, a leashed entity includes its holder and a
 * selected holder includes the entities leashed to it.</p>
 */
public final class EntitySelection {

    private EntitySelection() {
    }

    public static Set<Integer> include(Set<Integer> initial, Collection<Relation> relations) {
        Objects.requireNonNull(initial, "initial");
        Objects.requireNonNull(relations, "relations");
        Map<Integer, Relation> byId = new LinkedHashMap<>();
        for (Relation relation : relations) {
            byId.put(relation.id(), relation);
        }
        Set<Integer> selected = new LinkedHashSet<>(initial);
        Deque<Integer> pending = new ArrayDeque<>(selected);
        while (!pending.isEmpty()) {
            Relation relation = byId.get(pending.removeFirst());
            if (relation == null) {
                continue;
            }
            if (relation.vehicleId() != null && selected.add(relation.vehicleId())) {
                pending.addLast(relation.vehicleId());
            }
            for (int passenger : relation.passengerIds()) {
                if (selected.add(passenger)) {
                    pending.addLast(passenger);
                }
            }
            if (relation.leashHolderId() != null && selected.add(relation.leashHolderId())) {
                pending.addLast(relation.leashHolderId());
            }
            for (int leashed : relation.leashedIds()) {
                if (selected.add(leashed)) {
                    pending.addLast(leashed);
                }
            }
        }
        return Set.copyOf(selected);
    }

    /** One entity's pairing relations by recorded entity ID. */
    public record Relation(
            int id,
            Integer vehicleId,
            List<Integer> passengerIds,
            Integer leashHolderId,
            List<Integer> leashedIds) {

        public Relation {
            passengerIds = List.copyOf(Objects.requireNonNull(passengerIds, "passengerIds"));
            leashedIds = List.copyOf(Objects.requireNonNull(leashedIds, "leashedIds"));
        }

        public static Relation of(int id) {
            return new Relation(id, null, List.of(), null, List.of());
        }

        public Relation leashed(List<Integer> leashed) {
            return new Relation(id, vehicleId, passengerIds, leashHolderId, leashed);
        }
    }
}
