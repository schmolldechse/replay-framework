package dev.voldechse.replayframework.adapter.paper.argus;

import dev.voldechse.replayframework.adapter.paper.packet.clientbound.PacketCheckpointFamily;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.SortedMap;

/**
 * The contents of the maps that the scene of a world refers to: in item
 * frames, on entities and in the inventories of players, entities and blocks.
 * Finding them is costly, so it happens at the sampling interval.
 *
 * <p>Used on the server thread only.</p>
 */
public abstract class MapValue implements WatchValue<SortedMap<Integer, MapValue.State>> {

    /** A map is a square of this many pixels. */
    public static final int SIZE = 128;

    private final long interval;
    private SortedMap<Integer, State> reading;
    private long age;

    /** @param interval ticks between two looks */
    protected MapValue(long interval) {
        this.interval = Math.max(1L, interval);
    }

    /** One map at one moment. */
    public record State(byte scale, boolean locked, List<Object> decorations, byte[] colors) {
        public State {
            decorations = List.copyOf(decorations);
            Objects.requireNonNull(colors, "colors");
        }
    }

    /** A rectangle of a map's pixels, row by row. */
    public record Area(int x, int y, int width, int height, byte[] colors) {
    }

    /** Every map the scene refers to now, by its ID, with its own copy of the pixels. */
    protected abstract SortedMap<Integer, State> scan();

    /** The packet for a map; {@code area} is {@code null} when only the icons changed. */
    protected abstract Object packet(int id, State state, Area area);

    @Override
    public final String key() {
        return "map";
    }

    @Override
    public final PacketCheckpointFamily family() {
        return PacketCheckpointFamily.MAPS;
    }

    @Override
    public final SortedMap<Integer, State> read() {
        if (reading == null || ++age >= interval) {
            reading = scan();
            age = 0L;
        }
        return reading;
    }

    @Override
    public final List<Object> packets(SortedMap<Integer, State> maps) {
        return maps.entrySet().stream()
                .map(map -> whole(map.getKey(), map.getValue()))
                .toList();
    }

    @Override
    public final List<Object> changes(SortedMap<Integer, State> sent, SortedMap<Integer, State> current) {
        List<Object> packets = new ArrayList<>();
        for (Map.Entry<Integer, State> map : current.entrySet()) {
            State before = sent.get(map.getKey());
            State now = map.getValue();
            if (before == null || before.scale() != now.scale() || before.locked() != now.locked()) {
                packets.add(whole(map.getKey(), now));
                continue;
            }
            Area area = changed(before.colors(), now.colors());
            if (area != null || !before.decorations().equals(now.decorations())) {
                packets.add(packet(map.getKey(), now, area));
            }
        }
        return packets;
    }

    /** A map that left the scene is written in full when it returns. */
    @Override
    public final SortedMap<Integer, State> kept(
            SortedMap<Integer, State> sent, SortedMap<Integer, State> current) {
        return current;
    }

    private Object whole(int id, State state) {
        return packet(id, state, new Area(0, 0, SIZE, SIZE, state.colors().clone()));
    }

    /** The smallest rectangle that holds every changed pixel; {@code null} without one. */
    private static Area changed(byte[] before, byte[] now) {
        if (Arrays.equals(before, now)) {
            return null;
        }
        int left = SIZE;
        int top = SIZE;
        int right = -1;
        int bottom = -1;
        for (int index = 0; index < now.length; index++) {
            if (before[index] != now[index]) {
                left = Math.min(left, index % SIZE);
                right = Math.max(right, index % SIZE);
                top = Math.min(top, index / SIZE);
                bottom = Math.max(bottom, index / SIZE);
            }
        }
        int width = right - left + 1;
        int height = bottom - top + 1;
        byte[] colors = new byte[width * height];
        for (int row = 0; row < height; row++) {
            System.arraycopy(now, (top + row) * SIZE + left, colors, row * width, width);
        }
        return new Area(left, top, width, height, colors);
    }
}
