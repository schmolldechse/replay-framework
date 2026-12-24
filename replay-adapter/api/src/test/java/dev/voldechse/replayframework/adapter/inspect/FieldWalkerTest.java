package dev.voldechse.replayframework.adapter.inspect;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.api.diagnostics.inspect.PacketField;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class FieldWalkerTest {

    private final FieldWalker walker = new FieldWalker(List.of());

    private record Position(int x, double y) {
    }

    private static class Base {
        private final int id = 42;
    }

    private static final class Packet extends Base {
        private static final String IGNORED = "static";
        private final Position position = new Position(1, 2.5);
        private final Optional<String> name = Optional.of("chest");
        private final String missing = null;
        private final Map<String, int[]> slots = Map.of("main", new int[] {3, 4});
    }

    private static final class Loop {
        private final List<Object> children = new ArrayList<>();
    }

    @Test
    void walksFieldsRecordsAndContainers() {
        PacketField root = walker.walk("packet", new Packet());

        assertEquals("Packet", root.type());
        assertEquals(List.of("id", "position", "name", "missing", "slots"),
                root.children().stream().map(PacketField::name).toList());
        assertEquals(Optional.of("42"), root.children().get(0).value());
        assertEquals(Optional.of("2.5"), root.children().get(1).children().get(1).value());
        assertEquals(Optional.of("chest"), root.children().get(2).value());
        assertEquals(Optional.of("null"), root.children().get(3).value());
        PacketField main = root.children().get(4).children().getFirst();
        assertEquals("main", main.name());
        assertEquals(Optional.of("4"), main.children().get(1).value());
    }

    @Test
    void stopsAtCycles() {
        Loop loop = new Loop();
        loop.children.add(loop);

        PacketField root = walker.walk("loop", loop);

        assertEquals(Optional.of("(refers to an enclosing value)"),
                root.children().getFirst().children().getFirst().value());
    }

    @Test
    void boundsLargeValues() {
        PacketField list = walker.walk("list", IntStream.range(0, 100_000).boxed().toList());
        assertEquals(FieldWalker.MAX_CHILDREN, list.children().size());
        assertTrue(list.truncated());

        PacketField bytes = walker.walk("data", new byte[10_000]);
        assertEquals("byte[10000]", bytes.type());
        assertTrue(bytes.truncated());

        PacketField text = walker.walk("text", "x".repeat(10_000));
        assertEquals(FieldWalker.MAX_TEXT, text.value().orElseThrow().length());
        assertTrue(text.truncated());

        Object nested = "end";
        for (int level = 0; level < 40; level++) {
            nested = List.of(nested);
        }
        PacketField deep = walker.walk("deep", nested);
        while (!deep.children().isEmpty()) {
            deep = deep.children().getFirst();
        }
        assertTrue(deep.truncated());
    }

    @Test
    void asksRulesFirstAndSurvivesFailingOnes() {
        FieldWalker ruled = new FieldWalker(List.of(
                (name, value, walk) -> value instanceof Position position
                        ? Optional.of(walk.leaf(name, "Position", position.x() + "," + position.y()))
                        : Optional.empty(),
                (name, value, walk) -> {
                    if (value instanceof Loop) {
                        throw new IllegalStateException("broken");
                    }
                    return Optional.empty();
                }));

        PacketField root = ruled.walk("values", List.of(new Position(1, 2), new Loop()));

        assertEquals(Optional.of("1,2.0"), root.children().get(0).value());
        assertEquals(Optional.of("(not readable: IllegalStateException)"), root.children().get(1).value());
    }
}
