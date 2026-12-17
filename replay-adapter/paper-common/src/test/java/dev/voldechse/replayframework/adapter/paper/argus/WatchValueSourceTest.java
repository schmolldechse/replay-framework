package dev.voldechse.replayframework.adapter.paper.argus;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

class WatchValueSourceTest {

    private final Value weather = new Value("weather", "clear");
    private final Value border = new Value("border", "wide");
    private final WatchValueSource source = new WatchValueSource(List.of(weather, border));

    @Test
    void firstLookReturnsEveryValue() {
        assertEquals(List.of("weather=clear", "border=wide"), source.sample());
    }

    @Test
    void laterLooksReturnOnlyWhatChanged() {
        source.sample();
        assertEquals(List.of(), source.sample());

        weather.current = "rain";

        assertEquals(List.of("weather=rain"), source.sample());
        assertEquals(List.of(), source.sample());
    }

    @Test
    void aTakenOverValueIsNotFollowedUntilItIsReleased() {
        source.sample();
        source.mute(java.util.Set.of("weather"));
        weather.current = "rain";
        assertEquals(List.of(), source.sample());

        source.mute(java.util.Set.of());

        assertEquals(List.of("weather=rain"), source.sample());
    }

    private static final class Value implements WatchValue<String> {

        private final String name;
        private String current;

        private Value(String name, String current) {
            this.name = name;
            this.current = current;
        }

        @Override
        public String key() {
            return name;
        }

        @Override
        public String read() {
            return current;
        }

        @Override
        public List<Object> packets(String reading) {
            return List.of(name + "=" + reading);
        }
    }
}
