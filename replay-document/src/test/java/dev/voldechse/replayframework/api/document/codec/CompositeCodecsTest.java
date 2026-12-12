package dev.voldechse.replayframework.api.document.codec;

import dev.voldechse.replayframework.api.document.Codec;
import dev.voldechse.replayframework.api.document.DocumentException;
import dev.voldechse.replayframework.api.document.Field;
import dev.voldechse.replayframework.api.document.codec.reflect.RecordCodec;
import dev.voldechse.replayframework.api.document.io.Documents;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** {@link ObjectCodec} and {@link UnionCodec}. */
class CompositeCodecsTest {

    sealed interface Shape permits Circle, Square {
    }

    record Circle(int radius) implements Shape {
    }

    record Square(int side) implements Shape {
    }

    static final class Arena {
        final String name;
        final int size;

        Arena(String name, int size) {
            this.name = name;
            this.size = size;
        }
    }

    static final Field<String> NAME = Codecs.STRING.field("name");
    static final Field<Integer> SIZE = Codecs.INT.field("size").withDefault(16);

    @Test
    void objectCodecMapsClassesThroughFields() {
        Codec<Arena> codec = ObjectCodec.<Arena>builder("Arena")
                .field(NAME, arena -> arena.name)
                .field(SIZE, arena -> arena.size)
                .strict()
                .build(document -> new Arena(document.require(NAME), document.require(SIZE)));

        assertEquals("{\"name\":\"pit\",\"size\":8}", Documents.toJson(new Arena("pit", 8), codec));
        assertEquals(16, Documents.parse("{\"name\":\"pit\"}", codec).size);
        assertEquals(DocumentException.Kind.UNKNOWN_FIELD, assertThrows(DocumentException.class,
                () -> Documents.parse("{\"name\":\"pit\",\"x\":1}", codec)).kind());
    }

    @Test
    void unionCodecWritesTheDiscriminatorFirst() {
        Codec<Shape> codec = UnionCodec.builder(Shape.class)
                .variant("circle", Circle.class, RecordCodec.of(Circle.class))
                .variant("square", Square.class, RecordCodec.of(Square.class).strict())
                .build();

        assertEquals("{\"type\":\"circle\",\"radius\":2}", Documents.toJson(new Circle(2), codec));
        assertEquals(new Square(3), Documents.parse("{\"side\":3,\"type\":\"square\"}", codec));
        assertEquals("type: expected one of [circle, square], got \"triangle\"", assertThrows(
                DocumentException.class, () -> Documents.parse("{\"type\":\"triangle\"}", codec)).getMessage());
        assertEquals("type: required",
                assertThrows(DocumentException.class, () -> Documents.parse("{}", codec)).getMessage());
    }
}
