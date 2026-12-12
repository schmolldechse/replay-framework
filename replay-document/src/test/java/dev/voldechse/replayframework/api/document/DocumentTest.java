package dev.voldechse.replayframework.api.document;

import dev.voldechse.replayframework.api.document.node.ArrayNode;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.document.node.Node;
import dev.voldechse.replayframework.api.document.node.NullNode;
import dev.voldechse.replayframework.api.document.node.NumberNode;
import dev.voldechse.replayframework.api.document.node.StringNode;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** The core on its own: nodes, fields and the combinators of {@link Codec}. */
class DocumentTest {

    private static final Codec<String> STRING = Codec.of("string", StringNode::of, node -> {
        if (node instanceof StringNode string) {
            return string.value();
        }
        throw DocumentException.wrongType("string", node);
    });

    private static final Codec<Integer> INT = Codec.of("integer", value -> NumberNode.of(value), node -> {
        if (node instanceof NumberNode number) {
            return number.intValueExact();
        }
        throw DocumentException.wrongType("integer", node);
    });

    private static final Field<String> NAME = STRING.field("name");
    private static final Field<Integer> SIZE = INT.validate(size -> size > 0, "must be positive")
            .field("size").withDefault(16);

    private static Document document(String key, Node value) {
        return Document.of(key, value);
    }

    @Test
    void fieldsUseDefaultsButNeverHideWrongTypes() {
        assertEquals(16, Document.empty().require(SIZE));
        assertEquals(16, document("size", NullNode.INSTANCE).require(SIZE));
        assertEquals("size: expected integer, got string", assertThrows(DocumentException.class,
                () -> document("size", StringNode.of("big")).require(SIZE)).getMessage());
        assertEquals("size: must be positive", assertThrows(DocumentException.class,
                () -> document("size", NumberNode.of(0)).require(SIZE)).getMessage());
        assertEquals(Optional.empty(), Document.empty().get(NAME));
        assertEquals("name: required",
                assertThrows(DocumentException.class, () -> Document.empty().require(NAME)).getMessage());
    }

    @Test
    void fieldsReadFormerNames() {
        Field<String> renamed = STRING.field("title").withAliases("name");

        assertEquals("old", document("name", StringNode.of("old")).require(renamed));
        assertEquals("name: expected string, got number", assertThrows(DocumentException.class,
                () -> document("name", NumberNode.of(1)).require(renamed)).getMessage());
    }

    @Test
    void documentsAreImmutableAndMergeDeeply() {
        Document defaults = Document.builder().put("a", 1)
                .put("nested", Document.builder().put("x", 1).put("y", 2).build()).build();
        Document file = Document.builder().put("nested", document("y", NumberNode.of(3))).put("b", true).build();

        Document merged = defaults.merge(file);

        assertEquals("{\"a\":1,\"nested\":{\"x\":1,\"y\":3},\"b\":true}", merged.toString());
        assertEquals("{\"a\":1,\"nested\":{\"x\":1,\"y\":2}}", defaults.toString());
        assertEquals(document("y", NumberNode.of(3)), file.section("nested"));
        assertEquals(Document.empty(), file.section("missing"));
        assertEquals("b: expected object, got boolean",
                assertThrows(DocumentException.class, () -> file.section("b")).getMessage());
        assertThrows(UnsupportedOperationException.class, () -> merged.entries().clear());
    }

    @Test
    void containersReportThePathOfTheFailingElement() {
        Codec<Map<String, List<Integer>>> codec = INT.listOf().mapOf();
        Document valid = document("a", ArrayNode.of(NumberNode.of(1), NumberNode.of(2)));
        Document invalid = Document.builder()
                .put("a", ArrayNode.of(NumberNode.of(1)))
                .put("b", ArrayNode.of(NumberNode.of(3), StringNode.of("x")))
                .build();

        assertEquals(Map.of("a", List.of(1, 2)), codec.decode(valid));
        DocumentException failure = assertThrows(DocumentException.class, () -> codec.decode(invalid));
        assertEquals("b[1]: expected integer, got string", failure.getMessage());
        assertEquals(List.of("b", 1), failure.path());
        assertEquals(valid, codec.encode(Map.of("a", List.of(1, 2))));
    }

    @Test
    void setsRejectDuplicates() {
        assertEquals(Set.of("a", "b"), STRING.setOf().decode(ArrayNode.of(StringNode.of("a"), StringNode.of("b"))));
        assertEquals("[1]: duplicate element", assertThrows(DocumentException.class,
                () -> STRING.setOf().decode(ArrayNode.of(StringNode.of("a"), StringNode.of("a")))).getMessage());
    }

    @Test
    void combinatorsValidateConvertAndAllowNull() {
        Codec<Integer> port = INT.validate(value -> value > 0 && value < 65536, "must be a port");
        assertEquals("must be a port",
                assertThrows(DocumentException.class, () -> port.decode(NumberNode.of(0))).detail());
        assertThrows(DocumentException.class, () -> port.encode(70000));

        Codec<String> name = STRING.xmap(value -> {
            if (value.isBlank()) {
                throw new IllegalArgumentException("must not be blank");
            }
            return value;
        }, value -> value);
        assertEquals("must not be blank",
                assertThrows(DocumentException.class, () -> name.decode(StringNode.of(" "))).detail());

        assertNull(STRING.nullable().decode(NullNode.INSTANCE));
        assertEquals(Optional.empty(), STRING.optional().decode(NullNode.INSTANCE));
        assertEquals(Optional.of("x"), STRING.optional().decode(StringNode.of("x")));
        assertEquals(NullNode.INSTANCE, STRING.optional().encode(Optional.empty()));
    }

    @Test
    void numbersCompareByValue() {
        assertEquals(NumberNode.of(new java.math.BigDecimal("1.50")), NumberNode.of(1.5));
        assertEquals(NumberNode.of(new java.math.BigDecimal("1.50")).hashCode(), NumberNode.of(1.5).hashCode());
        assertThrows(IllegalArgumentException.class, () -> NumberNode.of(Double.NaN));
    }
}
