package dev.voldechse.replayframework.api.marker;

import dev.voldechse.replayframework.api.document.Shape;
import dev.voldechse.replayframework.api.document.DocumentException;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.document.node.Node;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.kyori.adventure.key.Key;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReplayMarkersTest {
    record Kill(UUID killer, String weapon) {
    }

    private static final MarkerKey<Kill> KILL = MarkerKey.of(Key.key("test_plugin", "kill"), Kill.class);

    @Test
    void writesTheDataNextToTimeTypeAndStyle() {
        UUID killer = UUID.fromString("00000000-0000-0000-0000-000000000001");
        Marker marker = Marker.of(Duration.ofSeconds(12), KILL, new Kill(killer, "bow"), "<red>");

        Node node = ReplayMarkers.KEY.codec().encode(List.of(marker));
        Document written = assertInstanceOf(Document.class,
                assertInstanceOf(dev.voldechse.replayframework.api.document.node.ArrayNode.class, node).get(0));

        assertEquals("test_plugin:kill", written.require("type", dev.voldechse.replayframework.api.document.codec.Codecs.STRING));
        assertEquals("bow", written.require("weapon", dev.voldechse.replayframework.api.document.codec.Codecs.STRING));
        assertEquals("<red>", written.require("style", dev.voldechse.replayframework.api.document.codec.Codecs.STRING));
    }

    @Test
    void readsWhatItWroteAndTheTypedDataBack() {
        UUID killer = UUID.fromString("00000000-0000-0000-0000-000000000001");
        Marker marker = Marker.of(Duration.ofMillis(1500), KILL, new Kill(killer, "bow"), null);

        List<Marker> read = ReplayMarkers.KEY.codec().decode(ReplayMarkers.KEY.codec().encode(List.of(marker)));

        assertEquals(List.of(marker), read);
        assertEquals(Optional.of(new Kill(killer, "bow")), read.get(0).data(KILL));
        assertEquals(Optional.empty(), read.get(0).data(ReplayMarkers.PLAIN));
    }

    @Test
    void keepsAMarkerOfAKindNobodyRegistered() {
        Document stored = Document.builder()
                .put("at", "PT3S")
                .put("type", "gone_plugin:thing")
                .put("score", 7L)
                .build();

        Marker marker = ReplayMarkers.KEY.codec().decode(
                dev.voldechse.replayframework.api.document.node.ArrayNode.of(List.of(stored))).get(0);

        assertEquals(Key.key("gone_plugin", "thing"), marker.type());
        assertTrue(marker.data().contains("score"));
        assertEquals(stored, ((dev.voldechse.replayframework.api.document.node.ArrayNode)
                ReplayMarkers.KEY.codec().encode(List.of(marker))).get(0));
    }

    @Test
    void rejectsDataThatUsesAReservedField() {
        Document data = Document.builder().put("at", 1L).build();

        assertThrows(IllegalArgumentException.class,
                () -> new Marker(Duration.ZERO, Key.key("a", "b"), data, Optional.empty()));
    }

    @Test
    void rejectsAMarkerWithoutATime() {
        Document stored = Document.builder().put("type", "a:b").build();

        assertThrows(DocumentException.class, () -> ReplayMarkers.KEY.codec().decode(
                dev.voldechse.replayframework.api.document.node.ArrayNode.of(List.of(stored))));
    }

    @Test
    void keepsTheEarliestMarkersWhenThereAreTooMany() {
        List<Marker> markers = new ArrayList<>();
        for (int index = ReplayMarkers.MAX_MARKERS + 5; index > 0; index--) {
            markers.add(new Marker(Duration.ofSeconds(index), Key.key("a", "b"), Document.empty(), Optional.empty()));
        }

        List<Marker> kept = ReplayMarkers.normalize(markers);

        assertEquals(ReplayMarkers.MAX_MARKERS, kept.size());
        assertEquals(Duration.ofSeconds(1), kept.get(0).at());
    }

    @Test
    void offersTheGivenKindsToTheEditor() {
        List<MarkerKey<?>> kinds = new ArrayList<>(List.of(ReplayMarkers.PLAIN));
        var key = ReplayMarkers.key(() -> kinds);
        kinds.add(KILL);

        Shape.Union union = assertInstanceOf(Shape.Union.class,
                assertInstanceOf(Shape.Sequence.class, key.codec().shape()).element());

        assertTrue(union.variants().containsKey("test_plugin:kill"));
        assertTrue(union.variants().containsKey("replay:plain"));
    }
}
