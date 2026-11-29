package dev.voldechse.replayframework.format.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.voldechse.replayframework.format.CorruptReplayArtifactException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class JsonTest {

    record Document(Integer number, String text, List<String> names) {
    }

    @Test
    void writesFieldsInRecordOrderAndLeavesOutNulls() {
        assertEquals("{\"number\":1,\"names\":[\"<a>\"]}",
                new String(Json.encode(new Document(1, null, List.of("<a>"))), StandardCharsets.UTF_8));
    }

    @Test
    void ignoresUnknownFieldsAndReadsAbsentOnesAsNull() throws Exception {
        Document document = decode("{\"number\":2,\"later\":{\"x\":[1,2]}}");

        assertEquals(2, document.number());
        assertNull(document.text());
        assertNull(document.names());
    }

    @Test
    void rejectsAmbiguousOrMalformedDocuments() {
        assertCorrupt("test has a duplicate field: number", "{\"number\":1,\"number\":2}");
        assertCorrupt("test has a duplicate field: a", "{\"names\":[],\"x\":{\"a\":1,\"a\":1}}");
        assertThrows(CorruptReplayArtifactException.class, () -> decode("{} {}"));
        assertCorrupt("test is not a JSON object", "[]");
        assertCorrupt("test is not valid JSON", "{number:1}");
        assertCorrupt("test has invalid fields", "{\"number\":1.5}");
        assertThrows(CorruptReplayArtifactException.class,
                () -> Json.parse(new byte[] {'{', '"', (byte) 0xC3, 0x28, '"', ':', '1', '}'}, "test"));
    }

    @Test
    void readsIntegerFieldsOfTheTreeStrictly() throws Exception {
        Json.Parsed parsed = Json.parse(bytes("{\"format\":3,\"bad\":1.5,\"text\":\"1\"}"), "test");

        assertEquals(3, Json.integer(parsed.tree(), "format", "test"));
        assertNull(Json.integer(parsed.tree(), "absent", "test"));
        assertThrows(CorruptReplayArtifactException.class, () -> Json.integer(parsed.tree(), "bad", "test"));
        assertThrows(CorruptReplayArtifactException.class, () -> Json.integer(parsed.tree(), "text", "test"));
    }

    private static Document decode(String json) throws CorruptReplayArtifactException {
        return Json.decode(Json.parse(bytes(json), "test"), Document.class, "test");
    }

    private static void assertCorrupt(String message, String json) {
        CorruptReplayArtifactException exception =
                assertThrows(CorruptReplayArtifactException.class, () -> decode(json));
        assertEquals(message, exception.getMessage());
    }

    private static byte[] bytes(String json) {
        return json.getBytes(StandardCharsets.UTF_8);
    }
}
