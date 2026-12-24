package dev.voldechse.replayframework.runtime.config;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.voldechse.replayframework.api.document.Field;
import dev.voldechse.replayframework.api.document.codec.Codecs;
import dev.voldechse.replayframework.api.document.io.Documents;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.document.node.Node;
import dev.voldechse.replayframework.runtime.ConfiguredRuntimeFixture;
import dev.voldechse.replayframework.runtime.storage.StorageProviders;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** The examples in docs/configuration.md list every setting with its default. */
class ConfigurationDocumentTest {

    private static final Pattern EXAMPLE = Pattern.compile("```json\\R(.*?)```", Pattern.DOTALL);

    @Test
    void theExamplesNameEverySettingWithItsDefault() throws Exception {
        Map<String, Node> documented = new TreeMap<>();
        examples().stream().filter(example -> !example.contains("type"))
                .forEach(example -> flatten(example, "", documented));
        Map<String, Field<?>> settings = new TreeMap<>();
        ReplayConfigurationLoaderTest.eachField(ConfigurationSchema.Root.SCHEMA, "", settings::put);
        settings.remove(ConfigurationSchema.VERSION_KEY);

        assertEquals(new TreeSet<>(settings.keySet()), new TreeSet<>(documented.keySet()));
        settings.forEach((path, field) -> {
            if (field.hasDefault()) {
                assertEquals(encodedDefault(field), documented.get(path), path);
            }
        });
    }

    @Test
    void theExamplesOfStoresNameEverySettingOfTheirType() throws Exception {
        StorageProviders providers = StorageProviders.load(ConfiguredRuntimeFixture.class.getClassLoader());
        List<String> types = new ArrayList<>();
        for (Document example : examples()) {
            if (!example.contains("type")) {
                continue;
            }
            String type = example.require(ConfigurationSchema.Storage.TYPE, Codecs.STRING);
            types.add(type);
            Document settings = example.without(ConfigurationSchema.Storage.TYPE);
            providers.find(type).orElseThrow().settings().fields().forEach(field -> {
                assertEquals(true, settings.contains(field.name()), type + "." + field.name());
                if (field.hasDefault()) {
                    assertEquals(encodedDefault(field), settings.node(field.name()).orElseThrow(), type + "." + field.name());
                }
            });
            assertEquals(List.of(), providers.find(type).orElseThrow().settings().validate(settings));
        }
        assertEquals(List.of("local", "s3", "sftp"), types);
    }

    private static <T> Node encodedDefault(Field<T> field) {
        return field.encode(field.defaultValue().orElseThrow());
    }

    private static List<Document> examples() throws Exception {
        return EXAMPLE.matcher(Files.readString(Path.of("..", "docs", "configuration.md"))).results()
                .map(match -> Documents.parse(match.group(1))).toList();
    }

    /** The values by their path. The stores and secrets of a section are values. */
    private static void flatten(Document section, String parent, Map<String, Node> target) {
        section.entries().forEach((name, node) -> {
            String path = parent + name;
            if (node instanceof Document inner && isSection(path)) {
                flatten(inner, path + ".", target);
            } else {
                target.put(path, node);
            }
        });
    }

    private static boolean isSection(String path) {
        var schema = ConfigurationSchema.Root.SCHEMA;
        for (String name : path.split("\\.")) {
            schema = schema == null ? null : schema.sections().get(name);
        }
        return schema != null;
    }
}
