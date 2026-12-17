package dev.voldechse.replayframework.adapter.paper.argus;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.SortedMap;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

class MapValueTest {

    private final SortedMap<Integer, byte[]> maps = new TreeMap<>();
    private final WatchValueSource source = new WatchValueSource(List.of(new MapValue(2L) {
        @Override
        protected SortedMap<Integer, State> scan() {
            SortedMap<Integer, State> found = new TreeMap<>();
            maps.forEach((id, colors) -> found.put(id, new State((byte) 0, false, List.of(), colors.clone())));
            return found;
        }

        @Override
        protected Object packet(int id, State state, Area area) {
            return id + " " + area.x() + "," + area.y() + " " + area.width() + "x" + area.height();
        }
    }));

    @Test
    void writesAMapInFullAndThenOnlyWhatChangedAtTheInterval() {
        byte[] colors = new byte[MapValue.SIZE * MapValue.SIZE];
        maps.put(7, colors);
        assertEquals(List.of("7 0,0 128x128"), source.sample());

        colors[3 * MapValue.SIZE + 5] = 1;
        colors[4 * MapValue.SIZE + 9] = 1;
        assertEquals(List.of(), source.sample());
        assertEquals(List.of("7 5,3 5x2"), source.sample());
    }

    @Test
    void writesAMapInFullAgainWhenItReturnsToTheScene() {
        maps.put(7, new byte[MapValue.SIZE * MapValue.SIZE]);
        source.sample();
        byte[] colors = maps.remove(7);
        source.sample();
        source.sample();

        maps.put(7, colors);
        source.sample();

        assertEquals(List.of("7 0,0 128x128"), source.sample());
    }
}
