package dev.voldechse.replayframework.api.document.codec;

import dev.voldechse.replayframework.api.document.Codec;
import dev.voldechse.replayframework.api.document.DocumentException;
import dev.voldechse.replayframework.api.document.io.Documents;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.key.Key;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CodecsTest {

    enum Mode { SURVIVAL, CREATIVE }

    private static DocumentException fails(Codec<?> codec, String json) {
        return assertThrows(DocumentException.class, () -> Documents.parse(json, codec));
    }

    private static <T> T decode(Codec<T> codec, String json) {
        return Documents.parse(json, codec);
    }

    @Test
    void integersAreExact() {
        assertEquals(42, decode(Codecs.INT, "42"));
        assertEquals(42, decode(Codecs.INT, "42.0"));
        assertEquals(DocumentException.Kind.INVALID, fails(Codecs.INT, "1.5").kind());
        assertEquals("number 3000000000 is out of range", fails(Codecs.INT, "3000000000").detail());
        assertEquals("expected integer, got string", fails(Codecs.INT, "\"42\"").detail());
        assertEquals(DocumentException.Kind.INVALID, fails(Codecs.BYTE, "128").kind());
        assertEquals(DocumentException.Kind.INVALID, fails(Codecs.BIG_INTEGER, "1e999999999").kind());
    }

    @Test
    void doublesRejectOverflow() {
        assertEquals(0.1, decode(Codecs.DOUBLE, "0.1"));
        assertEquals("0.1", Documents.toJson(Codecs.DOUBLE.encode(0.1)));
        assertEquals(DocumentException.Kind.INVALID, fails(Codecs.DOUBLE, "1e400").kind());
        assertThrows(IllegalArgumentException.class, () -> Codecs.DOUBLE.encode(Double.NaN));
    }

    @Test
    void textTypesUseIso() {
        Instant instant = Instant.parse("2026-12-07T10:15:30Z");
        assertEquals("\"2026-12-07T10:15:30Z\"", Documents.toJson(Codecs.INSTANT.encode(instant)));
        assertEquals(Duration.ofSeconds(15), decode(Codecs.DURATION, "\"PT15S\""));
        UUID id = UUID.fromString("123e4567-e89b-12d3-a456-426614174000");
        assertEquals(id, decode(Codecs.UUID_CODEC, "\"123e4567-e89b-12d3-a456-426614174000\""));
        assertArrayEquals(new byte[] {1, 2, 3}, decode(Codecs.BYTES, "\"AQID\""));
        assertEquals(Key.key("minecraft", "overworld"), decode(Codecs.key(), "\"minecraft:overworld\""));

        DocumentException invalid = fails(Codecs.INSTANT, "\"yesterday\"");
        assertEquals(DocumentException.Kind.INVALID, invalid.kind());
        assertEquals("expected ISO-8601 instant, got \"yesterday\"", invalid.detail());
    }

    @Test
    void floatsAreWrittenAsShortAsTheyRead() {
        assertEquals("0.1", Documents.toJson(Codecs.FLOAT.encode(0.1f)));
        assertEquals("1.0", Documents.toJson(Codecs.FLOAT.encode(1f)));
        assertEquals(0.1f, decode(Codecs.FLOAT, "0.1"));
        assertEquals("0.1", Documents.toJson(Codecs.DOUBLE.encode(0.1)));
    }

    @Test
    void enumsIgnoreCaseOnRead() {
        Codec<Mode> codec = Codecs.enumOf(Mode.class);
        assertEquals(Mode.CREATIVE, decode(codec, "\"creative\""));
        assertEquals("\"SURVIVAL\"", Documents.toJson(codec.encode(Mode.SURVIVAL)));
        assertEquals("expected one of [SURVIVAL, CREATIVE], got \"spectator\"",
                fails(codec, "\"spectator\"").detail());
    }

    @Test
    void mapsWithTypedKeys() {
        UUID id = UUID.fromString("123e4567-e89b-12d3-a456-426614174000");
        Codec<Map<UUID, Integer>> codec = Codecs.mapOf(UUID::toString, UUID::fromString, Codecs.INT);

        assertEquals(Map.of(id, 3), decode(codec, "{\"" + id + "\":3}"));
        assertEquals("nope: invalid key", fails(codec, "{\"nope\":3}").getMessage());
    }
}
