package dev.voldechse.replayframework.adapter.paper.argus;

import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketCheckpointFamily;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SequencedMap;
import java.util.function.Supplier;

/**
 * The part of a scoreboard that belongs to the scene: teams, the objective
 * below the names and its scores. It goes to the global track.
 *
 * <p>Used on the server thread only.</p>
 */
public abstract class ScoreboardValue implements WatchValue<SequencedMap<String, ScoreboardValue.Item>> {

    /**
     * One team, objective or score.
     *
     * @param identity what cannot change on a client, such as a team's members;
     *                 another identity removes the item and adds it again
     * @param shown what a client can change in place
     * @param add the packets that create it
     * @param change the packets that change it in place
     * @param remove the packets that remove it
     */
    public record Item(
            Object identity,
            Object shown,
            Supplier<List<Object>> add,
            Supplier<List<Object>> change,
            Supplier<List<Object>> remove) {
        public Item {
            Objects.requireNonNull(identity, "identity");
            Objects.requireNonNull(shown, "shown");
            Objects.requireNonNull(add, "add");
            Objects.requireNonNull(change, "change");
            Objects.requireNonNull(remove, "remove");
        }
    }

    /**
     * The items of the scene by a unique key, each before what depends on it:
     * an objective before its scores.
     */
    @Override
    public abstract SequencedMap<String, Item> read();

    @Override
    public final String key() {
        return "scoreboard";
    }

    @Override
    public PacketCheckpointFamily family() {
        return PacketCheckpointFamily.SCOREBOARD;
    }

    @Override
    public final List<Object> packets(SequencedMap<String, Item> reading) {
        return reading.values().stream().flatMap(item -> item.add().get().stream()).toList();
    }

    @Override
    public final List<Object> changes(SequencedMap<String, Item> sent, SequencedMap<String, Item> current) {
        List<Object> packets = new ArrayList<>();
        List<Map.Entry<String, Item>> before = new ArrayList<>(sent.entrySet());
        Collections.reverse(before);
        for (Map.Entry<String, Item> entry : before) {
            Item now = current.get(entry.getKey());
            if (now == null || !now.identity().equals(entry.getValue().identity())) {
                packets.addAll(entry.getValue().remove().get());
            }
        }
        for (Map.Entry<String, Item> entry : current.entrySet()) {
            Item was = sent.get(entry.getKey());
            Item now = entry.getValue();
            if (was == null || !was.identity().equals(now.identity())) {
                packets.addAll(now.add().get());
            } else if (!was.shown().equals(now.shown())) {
                packets.addAll(now.change().get());
            }
        }
        return packets;
    }

    @Override
    public final List<Object> leaving(SequencedMap<String, Item> sent) {
        return changes(sent, nothing());
    }

    /** An empty reading. */
    protected static SequencedMap<String, Item> nothing() {
        return new LinkedHashMap<>();
    }
}
