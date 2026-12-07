package dev.voldechse.replayframework.api.document.io;

import dev.voldechse.replayframework.api.document.DocumentException;
import dev.voldechse.replayframework.api.document.node.Document;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DocumentsTest {

    @Test
    void writesAtomicallyAsPrettyUtf8(@TempDir Path directory) throws Exception {
        Path file = directory.resolve("nested").resolve("config.json");
        Document document = Document.builder().put("name", "ärena").put("size", 8).build();

        Documents.write(file, document);

        assertEquals("{\n  \"name\": \"ärena\",\n  \"size\": 8\n}\n", Files.readString(file, StandardCharsets.UTF_8));
        assertEquals(document, Documents.read(file));
        try (var entries = Files.list(file.getParent())) {
            assertEquals(1, entries.count());
        }
    }

    @Test
    void readIfExistsIsEmptyForAbsentFiles(@TempDir Path directory) throws Exception {
        assertEquals(Optional.empty(), Documents.readIfExists(directory.resolve("absent.json")));
    }

    @Test
    void rootMustBeAnObject(@TempDir Path directory) throws Exception {
        Path file = directory.resolve("array.json");
        Files.writeString(file, "[1]");

        DocumentException notObject = assertThrows(DocumentException.class, () -> Documents.read(file));

        assertTrue(notObject.getMessage().startsWith("expected object"), notObject.getMessage());
    }
}
