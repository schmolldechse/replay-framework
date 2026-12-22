package dev.voldechse.replayframework.core.recording.track;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.checkpoint.ReplayCheckpoint;
import dev.voldechse.replayframework.format.checkpoint.StatePart;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Random;
import org.junit.jupiter.api.Test;

class CheckpointBaseTest {

    private static final int CHUNK_BYTES = 4096;

    private final CheckpointBase base = new CheckpointBase();

    @Test
    void holdsOnlyTheChunksThatDifferFromTheLastCompleteCheckpoint() {
        List<StatePart> first = terrain(100);
        List<StatePart> second = changed(first, 3, 40);

        assertEquals(new ReplayCheckpoint(0, first, List.of()), base.checkpoint(0, first, List.of()));
        ReplayCheckpoint stored = base.checkpoint(1, second, List.of());

        assertEquals(OptionalInt.of(0), stored.base());
        assertEquals(List.of(second.get(3).frames(), second.get(40).frames()),
                stored.state().stream().map(StatePart::frames).filter(frames -> !frames.isEmpty()).toList());
        assertEquals(second, stored.on(new ReplayCheckpoint(0, first, List.of())).state());
    }

    /** What is measured is the difference from the base, not from the checkpoint before. */
    @Test
    void becomesTheNewBaseOnceAQuarterChanged() {
        List<StatePart> state = terrain(100);
        base.checkpoint(0, state, List.of());
        List<Integer> bases = new ArrayList<>();
        for (int ordinal = 1; ordinal <= 6; ordinal++) {
            int from = ordinal * 10;
            state = changed(state, java.util.stream.IntStream.range(from, from + 10).toArray());
            bases.add(base.checkpoint(ordinal, state, List.of()).base().orElse(-1));
        }

        assertEquals(List.of(0, 0, -1, 3, 3, -1), bases);
    }

    @Test
    void chunksThatCameAndWentAreOnlyThoseOfTheState() {
        List<StatePart> first = terrain(100);
        base.checkpoint(0, first, List.of());
        List<StatePart> moved = new ArrayList<>(first.subList(10, 100));
        moved.addAll(terrain(110).subList(100, 110));

        ReplayCheckpoint stored = base.checkpoint(1, moved, List.of());

        assertEquals(moved, stored.on(new ReplayCheckpoint(0, first, List.of())).state());
    }

    @Test
    void aSmallStateIsAlwaysComplete() {
        List<StatePart> small = StatePart.single(List.of(packet(new byte[1024])));

        for (int ordinal = 0; ordinal < 3; ordinal++) {
            assertEquals(new ReplayCheckpoint(ordinal, small, List.of()), base.checkpoint(ordinal, small, List.of()));
        }
    }

    /** Whatever changes, a reader that has the base sees exactly the state of the barrier. */
    @Test
    void everyCheckpointRestoresItsStateWhateverHappensBetweenThem() {
        Random random = new Random(7);
        Map<Integer, ReplayCheckpoint> complete = new HashMap<>();
        List<StatePart> state = terrain(80);
        long stored = 0L;
        long full = 0L;
        for (int ordinal = 0; ordinal < 200; ordinal++) {
            List<StatePart> next = new ArrayList<>(state);
            for (int change = random.nextInt(6); change > 0; change--) {
                int index = random.nextInt(next.size());
                switch (random.nextInt(3)) {
                    case 0 -> next.set(index, new StatePart(next.get(index).key(), List.of(chunk(random))));
                    case 1 -> next.remove(index);
                    default -> next.add(new StatePart(1000L + random.nextInt(1_000_000), List.of(chunk(random))));
                }
            }
            state = next;
            ReplayCheckpoint checkpoint = base.checkpoint(ordinal, state, List.of());
            ReplayCheckpoint restored;
            if (checkpoint.base().isEmpty()) {
                complete.put(ordinal, checkpoint);
                restored = checkpoint;
            } else {
                restored = checkpoint.on(complete.get(checkpoint.base().getAsInt()));
            }
            assertEquals(state, restored.state(), "barrier " + ordinal);
            stored += checkpoint.frames().stream().mapToLong(frame -> frame.payload().length()).sum();
            full += (long) state.size() * CHUNK_BYTES;
        }
        assertTrue(stored < full / 4, stored + " of " + full + " bytes");
    }

    private static List<StatePart> changed(List<StatePart> state, int... indexes) {
        List<StatePart> changed = new ArrayList<>(state);
        for (int index : indexes) {
            byte[] bytes = state.get(index).frames().getFirst().payload().toByteArray();
            bytes[100]++;
            changed.set(index, new StatePart(state.get(index).key(), List.of(packet(bytes))));
        }
        return changed;
    }

    private static List<StatePart> terrain(int chunks) {
        List<StatePart> terrain = new ArrayList<>();
        for (int index = 0; index < chunks; index++) {
            byte[] bytes = new byte[CHUNK_BYTES];
            Arrays.fill(bytes, (byte) index);
            terrain.add(new StatePart(index, List.of(packet(bytes))));
        }
        return terrain;
    }

    private static RawPacketFrame chunk(Random random) {
        byte[] bytes = new byte[CHUNK_BYTES];
        random.nextBytes(bytes);
        return packet(bytes);
    }

    private static RawPacketFrame packet(byte[] bytes) {
        return RawPacketFrame.untimed(46, PacketPayload.copyOf(bytes));
    }
}
