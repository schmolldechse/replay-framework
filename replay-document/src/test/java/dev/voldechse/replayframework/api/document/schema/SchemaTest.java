package dev.voldechse.replayframework.api.document.schema;

import dev.voldechse.replayframework.api.document.DocumentException;
import dev.voldechse.replayframework.api.document.Field;
import dev.voldechse.replayframework.api.document.codec.Codecs;
import dev.voldechse.replayframework.api.document.io.Documents;
import dev.voldechse.replayframework.api.document.node.Document;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SchemaTest {

    private static final Field<String> NAME = Codecs.STRING.field("name");
    private static final Field<Integer> SIZE = Codecs.INT.validate(size -> size > 0, "must be positive")
            .field("size").withDefault(16);

    private final Schema schema = Schema.builder()
            .field(NAME)
            .field(SIZE)
            .section("storage", Schema.builder()
                    .field(Codecs.INT.field("port").withAliases("db-port"))
                    .field(Codecs.STRING.field("host").withDefault("localhost"))
                    .strict()
                    .build())
            .build();

    @Test
    void collectsEveryProblemWithItsPath() {
        List<DocumentException> problems = schema.validate(
                Documents.parse("{\"size\":-1,\"storage\":{\"port\":\"x\",\"extra\":1}}"));

        assertEquals(List.of("name: required", "size: must be positive", "storage.port: expected integer, got string",
                "storage.extra: unknown field"), problems.stream().map(DocumentException::getMessage).toList());
    }

    @Test
    void fillsDefaultsAndMovesFormerNames() {
        assertEquals("{\"size\":16,\"storage\":{\"host\":\"localhost\"}}", schema.defaults().toString());
        assertEquals("{\"name\":\"a\",\"size\":16,\"storage\":{\"port\":1,\"host\":\"localhost\"},\"own\":true}",
                schema.withDefaults(Documents.parse("{\"own\":true,\"name\":\"a\",\"storage\":{\"db-port\":1}}"))
                        .toString());
    }

    @Test
    void checkThrowsTheFirstProblemWithTheOthersSuppressed() {
        DocumentException first = assertThrows(DocumentException.class, () -> schema.check(Document.empty()));

        assertEquals("name: required", first.getMessage());
        assertEquals(1, first.getSuppressed().length);
    }
}
