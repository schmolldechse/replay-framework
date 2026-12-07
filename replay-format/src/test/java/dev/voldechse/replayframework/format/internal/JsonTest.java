package dev.voldechse.replayframework.format.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.api.document.Codec;
import dev.voldechse.replayframework.api.document.codec.reflect.DocumentNullable;
import dev.voldechse.replayframework.api.document.codec.reflect.RecordCodec;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.format.CorruptReplayArtifactException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class JsonTest {

    record Sample(@DocumentNullable Integer number, @DocumentNullable String text, List<String> names) {
    }

    private static final Codec<Sample> CODEC = RecordCodec.of(Sample.class);

    @Test
    void writesFieldsInRecordOrderAndLeavesOutNulls() {
        assertEquals("{\"number\":1,\"names\":[\"<a>\"]}",
                new String(Json.encode(new Sample(1, null, List.of("<a>")), CODEC), StandardCharsets.UTF_8));
    }

    @Test
    void ignoresUnknownFieldsAndReadsAbsentOnesAsNullOrEmpty() throws Exception {
        Sample sample = decode("{\"number\":2,\"later\":{\"x\":[1,2]}}");

        assertEquals(2, sample.number());
        assertNull(sample.text());
        assertEquals(List.of(), sample.names());
    }

    @Test
    void rejectsAmbiguousOrMalformedDocuments() {
        assertCorrupt("test is not valid JSON: ", "{\"number\":1,\"number\":2}");
        assertCorrupt("test is not valid JSON: ", "{\"names\":[],\"x\":{\"a\":1,\"a\":1}}");
        assertCorrupt("test is not valid JSON: ", "{} {}");
        assertCorrupt("test is not valid JSON: ", "{number:1}");
        assertCorrupt("test is not a JSON object", "[]");
        assertCorrupt("test has invalid fields: number: ", "{\"number\":1.5}");
        CorruptReplayArtifactException utf8 = assertThrows(CorruptReplayArtifactException.class,
                () -> Json.parse(new byte[] {'{', '"', (byte) 0xC3, 0x28, '"', ':', '1', '}'}, "test"));
        assertEquals("test is not valid UTF-8", utf8.getMessage());
    }

    @Test
    void requiresKeysAndFields() throws Exception {
        Document document = Json.parse(bytes("{\"names\":[],\"text\":null}"), "test");

        Json.requireKeys(document, "test", "names");
        CorruptReplayArtifactException absent = assertThrows(CorruptReplayArtifactException.class,
                () -> Json.requireKeys(document, "test", "names", "text"));
        assertEquals("test is missing the field text", absent.getMessage());
        assertEquals("x", Json.required("x", "test", "text"));
        assertThrows(CorruptReplayArtifactException.class, () -> Json.required(null, "test", "text"));
    }

    @Test
    void readsIntegerFieldsStrictly() throws Exception {
        Document document = Json.parse(bytes("{\"format\":3,\"bad\":1.5,\"text\":\"1\"}"), "test");

        assertEquals(Optional.of(3), Json.integer(document, "format", "test"));
        assertEquals(Optional.empty(), Json.integer(document, "absent", "test"));
        assertThrows(CorruptReplayArtifactException.class, () -> Json.integer(document, "bad", "test"));
        assertThrows(CorruptReplayArtifactException.class, () -> Json.integer(document, "text", "test"));
    }

    private static Sample decode(String json) throws CorruptReplayArtifactException {
        return Json.decode(Json.parse(bytes(json), "test"), CODEC, "test");
    }

    private static void assertCorrupt(String messageStart, String json) {
        CorruptReplayArtifactException exception =
                assertThrows(CorruptReplayArtifactException.class, () -> decode(json));
        assertTrue(exception.getMessage().startsWith(messageStart), exception.getMessage());
    }

    private static byte[] bytes(String json) {
        return json.getBytes(StandardCharsets.UTF_8);
    }
}
