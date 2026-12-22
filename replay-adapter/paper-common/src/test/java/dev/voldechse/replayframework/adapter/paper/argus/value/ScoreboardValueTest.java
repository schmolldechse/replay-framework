package dev.voldechse.replayframework.adapter.paper.argus.value;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.SequencedMap;
import org.junit.jupiter.api.Test;

class ScoreboardValueTest {

    private final SequencedMap<String, ScoreboardValue.Item> board = new LinkedHashMap<>();
    private final WatchValueSource source = new WatchValueSource(List.of(new ScoreboardValue() {
        @Override
        public SequencedMap<String, ScoreboardValue.Item> read() {
            return new LinkedHashMap<>(board);
        }
    }));

    @Test
    void changesInPlaceAndAddsAgainWhatAClientCannotChange() {
        board.put("team:red", item("red", "alex", "plain"));
        assertEquals(List.of("add red"), source.sample());
        assertEquals(List.of(), source.sample());

        board.put("team:red", item("red", "alex", "bold"));
        assertEquals(List.of("change red"), source.sample());

        board.put("team:red", item("red", "alex,sam", "bold"));
        assertEquals(List.of("remove red", "add red"), source.sample());
    }

    @Test
    void removesWhatDependsOnAnotherItemFirst() {
        board.put("objective:kills", item("objective", "kills", ""));
        board.put("score:alex", item("score", "alex", "1"));
        source.sample();

        board.clear();

        assertEquals(List.of("remove score", "remove objective"), source.sample());
    }

    private static ScoreboardValue.Item item(String name, String identity, String shown) {
        return new ScoreboardValue.Item(
                identity,
                shown,
                () -> List.of("add " + name),
                () -> List.of("change " + name),
                () -> List.of("remove " + name));
    }
}
