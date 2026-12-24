package dev.voldechse.replayframework.storage.provider;

import dev.voldechse.replayframework.api.document.DocumentException;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.document.node.Node;
import dev.voldechse.replayframework.api.document.node.StringNode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

final class SecretTest {

    @TempDir
    Path dataDirectory;

    @Test
    void isReadFromTheEnvironment() {
        // The one variable every machine has.
        assertEquals(System.getenv("PATH"), new Secret.Environment("PATH").read(dataDirectory));
        assertEquals("environment variable REPLAY_TEST_ABSENT is not set",
                problemOf(new Secret.Environment("REPLAY_TEST_ABSENT")));
    }

    @Test
    void isReadFromAFileWithoutTheLineBreakAtItsEnd() throws IOException {
        Secret secret = new Secret.InFile(Path.of("secrets", "database"));
        assertEquals("file secrets/database does not exist in the plugin directory", problemOf(secret));

        Path file = Files.createDirectory(dataDirectory.resolve("secrets")).resolve("database");
        for (String ending : List.of("", "\n", "\r\n")) {
            Files.writeString(file, " two words " + ending);
            assertEquals(" two words ", secret.read(dataDirectory));
        }
        Files.writeString(file, "\n");
        assertEquals("file secrets/database is empty", problemOf(secret));
        assertEquals("file secrets cannot be read", problemOf(new Secret.InFile(Path.of("secrets"))));
    }

    @Test
    void isWrittenAsThePlaceItIsKeptAt() {
        Document variable = Document.builder().put("env", "REPLAY_DB_PASSWORD").build();
        Document file = Document.builder().put("file", "secrets/database").build();
        assertEquals(new Secret.Environment("REPLAY_DB_PASSWORD"), SettingCodecs.SECRET.decode(variable));
        assertEquals(new Secret.InFile(Path.of("secrets/database")), SettingCodecs.SECRET.decode(file));
        for (Document place : List.of(variable, file)) {
            assertEquals(place, SettingCodecs.SECRET.encode(SettingCodecs.SECRET.decode(place)));
        }
        assertEquals(Optional.empty(), SettingCodecs.OPTIONAL_SECRET.decode(Document.empty()));
        assertEquals(Document.empty(), SettingCodecs.OPTIONAL_SECRET.encode(Optional.empty()));
    }

    @Test
    void isNeverTakenFromTheConfigurationItself() {
        for (Node written : List.of(StringNode.of("in-plain-sight"), Document.empty(),
                Document.builder().put("value", "in-plain-sight").build(),
                Document.builder().put("env", "NAME").put("file", "in-plain-sight").build())) {
            String problem = assertThrows(DocumentException.class,
                    () -> SettingCodecs.SECRET.decode(written)).getMessage();
            assertEquals("must name where the secret is kept, {\"env\": \"NAME\"} or {\"file\": \"secrets/name\"}",
                    problem);
        }
        assertFalse(assertThrows(DocumentException.class, () -> SettingCodecs.OPTIONAL_SECRET.decode(
                StringNode.of("in-plain-sight"))).getMessage().contains("in-plain-sight"));
        assertEquals("file: must remain below the plugin data directory", assertThrows(DocumentException.class,
                () -> SettingCodecs.SECRET.decode(Document.builder().put("file", "../outside").build())).getMessage());
    }

    private String problemOf(Secret secret) {
        return assertThrows(IllegalArgumentException.class, () -> secret.read(dataDirectory)).getMessage();
    }
}
