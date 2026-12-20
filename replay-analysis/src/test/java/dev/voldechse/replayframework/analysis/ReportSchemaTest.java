package dev.voldechse.replayframework.analysis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.networknt.schema.InputFormat;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.ValidationMessage;
import dev.voldechse.replayframework.format.track.SubjectSpec;
import dev.voldechse.replayframework.format.track.SubjectStateTrack;
import dev.voldechse.replayframework.format.track.TrackId;
import dev.voldechse.replayframework.format.track.TrackSpec;
import dev.voldechse.replayframework.format.track.TrackSubject;
import dev.voldechse.replayframework.format.track.WorldDimension;
import dev.voldechse.replayframework.format.track.WorldTrack;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The schema the viewer's types and checks are generated from, against what is written. */
class ReportSchemaTest {

    private static final Class<?> SCHEMA_OWNER = ReplayAnalyzer.class;

    @TempDir
    Path root;

    @Test
    void aFreshReportFitsTheSchema() throws Exception {
        List<TrackSpec> tracks = List.of(
                new WorldTrack(new TrackId(1), "minecraft:overworld",
                        new WorldDimension("minecraft:overworld", -64, 384)),
                new SubjectStateTrack(new TrackId(2),
                        SubjectSpec.player(TrackSubject.player(UUID.randomUUID()), "Steve"), List.of()));
        TestReplay.write(root, tracks);
        TestReplay.addDiagnostics(root, tracks);

        byte[] report = new ReplayReportCodec().encode(
                new ReplayAnalyzer("test", ReplayAnalyzer.DEFAULT_BUCKET).analyze(ReplayDirectory.open(root)));

        assertEquals(Set.of(), validate("replay-report.schema.json", report));
    }

    /** The example of the viewer is a real recording, with every part filled. */
    @Test
    void theExampleOfTheViewerFitsTheSchema() throws Exception {
        byte[] example = Files.readAllBytes(Path.of("..", "replay-viewer", "src", "lib", "fixtures", "report.json"));

        assertEquals(Set.of(), validate("replay-report.schema.json", example));
    }

    @Test
    void unknownFieldsAreNoticed() throws Exception {
        assertFalse(validate("replay-report.schema.json", "{\"surprise\":1}".getBytes(StandardCharsets.UTF_8))
                .isEmpty());
    }

    /**
     * Validates against a schema of this module, made strict: a field the
     * schema does not name fails here, so a new field cannot be forgotten.
     * Readers of the schema stay lenient.
     */
    private static Set<ValidationMessage> validate(String schema, byte[] document) throws IOException {
        try (InputStream input = SCHEMA_OWNER.getResourceAsStream("/schema/" + schema)) {
            JsonObject root = JsonParser.parseString(new String(input.readAllBytes(), StandardCharsets.UTF_8))
                    .getAsJsonObject();
            close(root);
            root.getAsJsonObject("definitions").entrySet().forEach(entry -> close(entry.getValue().getAsJsonObject()));
            root.remove("$id");
            return JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V7)
                    .getSchema(root.toString())
                    .validate(new String(document, StandardCharsets.UTF_8), InputFormat.JSON);
        }
    }

    private static void close(JsonObject definition) {
        if (definition.has("properties")) {
            definition.addProperty("additionalProperties", false);
        }
    }
}
