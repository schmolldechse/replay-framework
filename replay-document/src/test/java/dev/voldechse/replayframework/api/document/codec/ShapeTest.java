package dev.voldechse.replayframework.api.document.codec;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import dev.voldechse.replayframework.api.document.Codec;
import dev.voldechse.replayframework.api.document.Shape;
import dev.voldechse.replayframework.api.document.codec.reflect.TypeCodecs;
import dev.voldechse.replayframework.api.document.node.StringNode;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ShapeTest {

    private enum Side {
        RED, BLUE
    }

    private record Team(String name, List<UUID> members) {
    }

    private record Match(int round, Map<Side, Team> teams, Optional<Duration> overtime) {
    }

    private record Bracket(String match, List<Bracket> feeders) {
    }

    private sealed interface Highlight permits Ace {
    }

    private record Ace(UUID player) implements Highlight {
    }

    @Test
    void aRecordTellsItsPropertiesDownToTheNamesOfAnEnum() {
        Shape.Structure match = (Shape.Structure) TypeCodecs.standard().codec(Match.class).shape();

        List<Shape.Property> properties = match.properties().get();
        assertEquals("Match", match.name());
        assertEquals(new Shape.Property("round", true, new Shape.Numeric(true)), properties.get(0));
        assertEquals(new Shape.Property("overtime", false, Shape.text(Shape.Format.DURATION)), properties.get(2));

        Shape.Dictionary teams = (Shape.Dictionary) properties.get(1).shape();
        assertEquals(new Shape.Choice(List.of("RED", "BLUE")), teams.key());
        Shape.Property members = ((Shape.Structure) teams.value()).properties().get().get(1);
        assertEquals(new Shape.Sequence(Shape.text(Shape.Format.UUID), false), members.shape());
    }

    @Test
    void aTypeThatContainsItselfKeepsItsIdentity() {
        Shape.Structure bracket = (Shape.Structure) TypeCodecs.standard().codec(Bracket.class).shape();

        Shape.Sequence feeders = (Shape.Sequence) bracket.properties().get().get(1).shape();
        assertSame(bracket.identity(), ((Shape.Structure) feeders.element()).identity());
    }

    @Test
    void aUnionTellsItsVariants() {
        Codec<Highlight> codec = UnionCodec.builder(Highlight.class)
                .variant("ace", Ace.class, TypeCodecs.standard().codec(Ace.class))
                .build();

        Shape.Union union = (Shape.Union) ((Shape.Sequence) codec.listOf().shape()).element();
        assertEquals("type", union.discriminator());
        assertEquals(List.of("ace"), List.copyOf(union.variants().keySet()));
    }

    @Test
    void combinatorsKeepTheShapeAndAnUnknownCodecSaysNothing() {
        assertEquals(new Shape.Numeric(true), Codecs.INT.validate(value -> value > 0, "positive").shape());
        assertEquals(Shape.text(Shape.Format.PLAIN), Codecs.STRING.xmap(text -> text, text -> text).shape());
        assertEquals(Shape.text(Shape.Format.UUID), Codecs.UUID_CODEC.optional().shape());
        assertEquals(new Shape.Sequence(new Shape.Bool(), true), Codecs.BOOLEAN.setOf().shape());
        assertEquals(Shape.any(), Codec.of("own", StringNode::of, node -> "x").shape());
    }
}
