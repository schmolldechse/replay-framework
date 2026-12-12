package dev.voldechse.replayframework.api.document.codec.reflect;

import dev.voldechse.replayframework.api.document.Codec;
import dev.voldechse.replayframework.api.document.DocumentException;
import dev.voldechse.replayframework.api.document.io.Documents;
import dev.voldechse.replayframework.api.document.type.ValueType;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class TypeCodecsTest {

    record Leaf(String name) {
    }

    @Test
    void valueTypesKeepTheirTypeArguments() {
        ValueType<Map<UUID, List<Leaf>>> type = new ValueType<>() {};

        assertEquals("java.util.Map<java.util.UUID, java.util.List<"
                + Leaf.class.getName() + ">>", type.toString());
        assertEquals(Map.class, type.rawType());
        assertEquals(new ValueType<Map<UUID, List<Leaf>>>() {}, type);
        assertNotEquals(new ValueType<Map<UUID, List<String>>>() {}, type);
        assertEquals(ValueType.of(Integer.class), ValueType.of(int.class));
        assertEquals(Integer.class, ValueType.of(int.class).rawType());
    }

    @Test
    void valueTypesNeedConcreteArguments() {
        assertThrows(IllegalStateException.class, TypeCodecsTest::captureVariable);
    }

    private static <T> ValueType<List<T>> captureVariable() {
        return new ValueType<>() {};
    }

    @Test
    void derivesCodecsForNestedGenericTypes() {
        Codec<Map<String, List<Optional<Set<Leaf>>>>> codec =
                TypeCodecs.standard().codec(new ValueType<Map<String, List<Optional<Set<Leaf>>>>>() {});
        Map<String, List<Optional<Set<Leaf>>>> value =
                Map.of("a", List.of(Optional.of(Set.of(new Leaf("x"))), Optional.empty()));

        String json = Documents.toJson(value, codec);

        assertEquals("{\"a\":[[{\"name\":\"x\"}],null]}", json);
        assertEquals(value, Documents.parse(json, codec));
        assertEquals(List.of("a", 1), assertThrows(DocumentException.class,
                () -> Documents.parse("{\"a\":[null,[{}]]}", codec)).path().subList(0, 2));
    }

    @Test
    void cachesOneCodecPerType() {
        assertSame(TypeCodecs.standard().codec(new ValueType<List<Leaf>>() {}),
                TypeCodecs.standard().codec(new ValueType<List<Leaf>>() {}));
        assertSame(RecordCodec.of(Leaf.class), TypeCodecs.standard().codec(Leaf.class));
    }

    @Test
    void customCodecsApplyEverywhere() {
        Codec<Leaf> upper = dev.voldechse.replayframework.api.document.codec.Codecs.STRING
                .xmap(Leaf::new, Leaf::name);
        TypeCodecs custom = TypeCodecs.builder().codec(Leaf.class, upper).build();

        assertEquals("[\"x\"]", Documents.toJson(List.of(new Leaf("x")),
                custom.codec(new ValueType<List<Leaf>>() {})));
        assertThrows(IllegalArgumentException.class, () -> custom.record(Leaf.class));
    }

    @Test
    void unsupportedTypesFailEarly() {
        assertThrows(IllegalArgumentException.class,
                () -> TypeCodecs.standard().codec(new ValueType<List<StringBuilder>>() {}));
    }
}
