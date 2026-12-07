package dev.voldechse.replayframework.api.document.format.json;

import dev.voldechse.replayframework.api.document.DocumentException;
import dev.voldechse.replayframework.api.document.format.DocumentFormat;
import dev.voldechse.replayframework.api.document.format.DuplicateKeys;
import dev.voldechse.replayframework.api.document.format.ParseOptions;
import dev.voldechse.replayframework.api.document.format.Style;
import dev.voldechse.replayframework.api.document.node.ArrayNode;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.document.node.Node;
import dev.voldechse.replayframework.api.document.node.NumberNode;
import dev.voldechse.replayframework.api.document.node.StringNode;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JsonFormatTest {

    private final DocumentFormat json = JsonFormat.standard();

    @Test
    void roundTripsEveryKindInOrder() {
        String text = "{\"b\":1,\"a\":[true,null,\"x\",1.50,-2E+3],\"c\":{}}";

        Node node = json.read(text);

        assertEquals(text, json.write(node, Style.COMPACT));
        Document document = assertInstanceOf(Document.class, node);
        assertEquals(List.of("b", "a", "c"), List.copyOf(document.keys()));
    }

    @Test
    void writesPrettyWithTwoSpacesAndNoHtmlEscaping() {
        Document document = Document.builder()
                .put("name", "<arena> & 'friends'")
                .put("empty", Document.empty())
                .put("list", ArrayNode.of(NumberNode.of(1)))
                .build();

        assertEquals("""
                {
                  "name": "<arena> & 'friends'",
                  "empty": {},
                  "list": [
                    1
                  ]
                }""", json.write(document, Style.PRETTY));
    }

    @Test
    void canonicalSortsKeysAndNormalizesNumbers() {
        Node first = json.read("{\"z\":1.500,\"a\":{\"y\":1E+2,\"b\":-0.0}}");
        Node second = json.read("{\"a\":{\"b\":0,\"y\":100},\"z\":1.5}");

        String canonical = json.write(first, Style.CANONICAL);

        assertEquals("{\"a\":{\"b\":0,\"y\":100},\"z\":1.5}", canonical);
        assertEquals(canonical, json.write(second, Style.CANONICAL));
        assertEquals(first, second);
    }

    @Test
    void writesDoublesAndWholeNumbersAsGsonDoes() {
        com.google.gson.Gson gson = new com.google.gson.Gson();
        double[] doubles = {0.0, -0.5, 0.1, 1.0, 17.5, 1.0E-5, 0.00123, 9_999_999.0, 1.0E7, 1.0E10,
                123456.789, Math.PI, -2.5E-12, Double.MAX_VALUE, Double.MIN_VALUE};
        for (double value : doubles) {
            assertEquals(gson.toJson(value), json.write(NumberNode.of(value), Style.COMPACT), "double " + value);
        }
        long[] longs = {0, 1, -7, 10_000_000, 16_777_216, 12_345_678, 1L << 40, Long.MAX_VALUE, Long.MIN_VALUE};
        for (long value : longs) {
            assertEquals(gson.toJson(value), json.write(NumberNode.of(value), Style.COMPACT), "long " + value);
        }
        assertEquals("0.50", json.write(json.read("0.50"), Style.COMPACT), "a parsed number keeps its digits");
        assertEquals("16777216", json.write(NumberNode.of(16_777_216.0), Style.COMPACT),
                "a double without digits beyond its exponent is written as the whole number");
    }

    @Test
    void keepsNumbersExact() {
        NumberNode number = assertInstanceOf(NumberNode.class, json.read("123456789012345678901234567890.000001"));

        assertEquals(new BigDecimal("123456789012345678901234567890.000001"), number.value());
    }

    @Test
    void rejectsDuplicateKeysUnlessLastWins() {
        DocumentException duplicate = assertThrows(DocumentException.class, () -> json.read("{\"a\":1,\"a\":2}"));
        assertEquals(DocumentException.Kind.SYNTAX, duplicate.kind());
        assertTrue(duplicate.getMessage().contains("duplicate key \"a\""), duplicate.getMessage());

        DocumentFormat lenient = json.withOptions(
                ParseOptions.DEFAULT.withDuplicateKeys(DuplicateKeys.LAST_WINS));
        assertEquals(Document.of("a", NumberNode.of(2)), lenient.read("{\"a\":1,\"a\":2}"));
    }

    @Test
    void rejectsTrailingDataUnlessAllowed() {
        assertEquals(DocumentException.Kind.SYNTAX,
                assertThrows(DocumentException.class, () -> json.read("{} {}")).kind());
        assertEquals(DocumentException.Kind.SYNTAX,
                assertThrows(DocumentException.class, () -> json.read("{}x")).kind());

        DocumentFormat lenient = json.withOptions(ParseOptions.DEFAULT.withTrailingData(true));
        assertEquals(Document.empty(), lenient.read("{} {}"));
    }

    @Test
    void rejectsMalformedAndLenientJson() {
        for (String malformed : List.of("", "{", "{'a':1}", "{a:1}", "[1,]", "NaN", "{\"a\":1,}", "// x\n{}")) {
            DocumentException failure = assertThrows(DocumentException.class, () -> json.read(malformed), malformed);
            assertEquals(DocumentException.Kind.SYNTAX, failure.kind(), malformed);
        }
    }

    @Test
    void enforcesDepthAndLengthLimits() {
        DocumentFormat limited = json.withOptions(ParseOptions.DEFAULT.withMaxDepth(2).withMaxLength(32));

        assertEquals(ArrayNode.of(ArrayNode.empty()), limited.read("[[]]"));
        assertEquals(DocumentException.Kind.LIMIT,
                assertThrows(DocumentException.class, () -> limited.read("[[[]]]")).kind());
        assertEquals(DocumentException.Kind.LIMIT,
                assertThrows(DocumentException.class, () -> limited.read("\"" + "x".repeat(64) + "\"")).kind());
    }

    @Test
    void skipsByteOrderMark() {
        assertEquals(Document.empty(), json.read("﻿{}"));
    }

    @Test
    void escapesControlCharactersAndKeepsUnicode() {
        Node node = StringNode.of("line\nbreak \"quoted\" äöü 😀");

        String text = json.write(node, Style.COMPACT);

        assertEquals("\"line\\nbreak \\\"quoted\\\" äöü 😀\"", text);
        assertEquals(node, json.read(text));
    }
}
