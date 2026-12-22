package dev.voldechse.replayframework.runtime.config;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.voldechse.replayframework.api.document.node.Document;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReplayConfigurationLoaderTest {

    @Test
    void createsSafeLocalDefaultsOnFirstLoadAndLeavesTheFileAlone() throws Exception {
        Path dataDirectory = dev.voldechse.replayframework.runtime.ConfiguredRuntimeFixture.create("replay-config-loader-");
        ReplayConfigurationLoader loader = newLoader();

        ReplayRuntimeConfiguration first = loader.load(dataDirectory);
        Path configFile = dataDirectory.resolve("config.json");
        assertFalse(Files.notExists(configFile));
        assertEquals("main", first.storage().active());
        assertEquals(Set.of("main"), first.storage().stores().keySet());
        assertEquals("local", first.storage().stores().get("main").provider().type());

        String customized = Files.readString(configFile).replace("replay-storage", "elsewhere");
        Files.writeString(configFile, customized);
        ReplayRuntimeConfiguration second = loader.load(dataDirectory);

        assertEquals(Document.builder().put("root", "elsewhere").build(),
                second.storage().stores().get("main").values());
        assertEquals(customized, Files.readString(configFile));
    }

    @Test
    void takesSeveralStoresAndTheOneForNewRecordings() throws Exception {
        ReplayRuntimeConfiguration.StorageSettings storage = loadStores("archive", """
                {
                  "main": {"type": "local", "root": "replay-storage"},
                  "archive": {"type": "s3", "bucket": "replays", "region": "us-east-1"}
                }""").storage();

        assertEquals("archive", storage.active());
        assertEquals(List.of("main", "archive"), List.copyOf(storage.stores().keySet()));
        assertEquals("s3", storage.stores().get("archive").provider().type());
        assertFalse(storage.toString().contains("replays"), "the settings may tell where a store lies");
    }

    @Test
    void namesTheStoreWhoseSettingsAreWrong() {
        assertEquals("storage.stores.main.type: expected one of [local, memory, s3, sftp], got \"ftp\"",
                problemOf("main", "{\"main\": {\"type\": \"ftp\"}}"));
        assertEquals("storage.stores.main.type: required", problemOf("main", "{\"main\": {}}"));
        assertEquals("storage.stores.main.bucket: unknown field",
                problemOf("main", "{\"main\": {\"type\": \"local\", \"bucket\": \"replays\"}}"));
        assertEquals("storage: active must name one of the stores [main], got \"archive\"",
                problemOf("archive", "{\"main\": {\"type\": \"local\"}}"));
        assertEquals("storage: active must name one of the stores [], got \"main\"", problemOf("main", "{}"));
    }

    private static String problemOf(String active, String stores) {
        return assertThrows(IllegalArgumentException.class, () -> loadStores(active, stores)).getMessage();
    }

    private static ReplayRuntimeConfiguration loadStores(String active, String stores) throws Exception {
        Path dataDirectory = Files.createTempDirectory("replay-config-loader-stores-");
        JsonObject root = JsonParser.parseString(FILE_BEFORE_VERSIONS).getAsJsonObject();
        JsonObject storage = root.getAsJsonObject("storage");
        storage.addProperty("active", active);
        storage.add("stores", JsonParser.parseString(stores));
        Files.writeString(dataDirectory.resolve("config.json"), root.toString());
        return newLoader().load(dataDirectory);
    }

    /** The default file without a version; its password is one every machine has. */
    private static final String FILE_BEFORE_VERSIONS = """
            {
              "postgresql": {
                "jdbcUrl": "jdbc:postgresql://127.0.0.1:5432/replay",
                "username": "replay",
                "password": {"env": "PATH"},
                "minimumIdle": 1,
                "maximumPoolSize": 8,
                "connectionTimeout": "PT10S",
                "validationTimeout": "PT5S",
                "idleTimeout": "PT5M",
                "maxLifetime": "PT30M",
                "socketTimeout": "PT30S",
                "statementTimeout": "PT20S"
              },
              "storage": {
                "active": "main",
                "stores": {
                  "main": {
                    "type": "local",
                    "root": "replay-storage"
                  }
                }
              },
              "recording": {
                "workspaceRoot": "replay-work",
                "maxSegmentBytes": 67108864,
                "maxSegmentDuration": "PT30S",
                "checkpointInterval": "PT30S",
                "checkpointTickBudget": "PT0.002S",
                "maxQueueBytes": 33554432,
                "keepFailedWork": "PT168H",
                "publishRetryWindow": "PT24H"
              },
              "playback": {
                "workDirectory": "playback-work",
                "cacheRoot": "playback-cache",
                "cacheMaxBytes": 2147483648,
                "preloadAhead": "PT30S",
                "retainBehind": "PT30S",
                "minimumResumeBuffer": "PT3S",
                "maximumOutboundDelay": "PT1S",
                "memoryBudgetBytes": 536870912,
                "diskBudgetBytes": 2147483648,
                "maxParallelFetches": 4,
                "diagnostics": {
                  "stallThreshold": "PT1S",
                  "slowLoadThreshold": "PT0.25S",
                  "reloadWindow": "PT5S",
                  "logAlerts": false,
                  "logOnClose": false
                }
              },
              "shutdown": {
                "timeout": "PT30S"
              },
              "diagnostics": {
                "publisher": "FILE",
                "bytebinUrl": "",
                "inspector": {
                  "enabled": false,
                  "idleTimeout": "PT30M"
                }
              },
              "viewerUrl": "",
              "relay": {
                "url": "",
                "token": {}
              },
              "editor": {
                "enabled": false,
                "idleTimeout": "PT30M"
              }
            }
            """;

    @Test
    void readsAFileWrittenBeforeVersionsWithoutTouchingIt() throws Exception {
        Path dataDirectory = Files.createTempDirectory("replay-config-loader-old-");
        Path configFile = dataDirectory.resolve("config.json");
        Files.writeString(configFile, FILE_BEFORE_VERSIONS);

        ReplayRuntimeConfiguration configuration = newLoader().load(dataDirectory);

        assertEquals("main", configuration.storage().active());
        assertEquals(Duration.ofSeconds(1), configuration.playback().maximumOutboundDelay());
        assertEquals(Duration.ofMillis(250), configuration.playback().diagnostics().slowLoadThreshold());
        assertEquals(Duration.ofDays(7), configuration.recording().keepFailedWork());
        assertEquals(FILE_BEFORE_VERSIONS, Files.readString(configFile));
    }

    @Test
    void defaultsKeepFailedWorkWhenTheFieldIsMissing() throws Exception {
        Path dataDirectory = Files.createTempDirectory("replay-config-loader-default-");
        Path configFile = dataDirectory.resolve("config.json");
        Files.writeString(configFile, FILE_BEFORE_VERSIONS.replace(
                ",\n                \"keepFailedWork\": \"PT168H\"", ""));

        ReplayRuntimeConfiguration configuration = newLoader().load(dataDirectory);

        assertEquals(Duration.ofDays(7), configuration.recording().keepFailedWork());
        assertEquals(Duration.ofHours(24), configuration.recording().publishRetryWindow());
    }

    @Test
    void writesTheSameDefaultsAsBeforeWithAVersionFirst() throws Exception {
        Path dataDirectory = Files.createTempDirectory("replay-config-loader-template-");
        assertThrows(IllegalArgumentException.class, () -> newLoader().load(dataDirectory));

        JsonObject written = JsonParser.parseString(
                Files.readString(dataDirectory.resolve("config.json"))).getAsJsonObject();
        assertEquals("_version", written.keySet().iterator().next());
        assertEquals(1, written.remove("_version").getAsInt());
        JsonObject before = JsonParser.parseString(FILE_BEFORE_VERSIONS).getAsJsonObject();
        before.getAsJsonObject("postgresql").add(
                "password", JsonParser.parseString("{\"file\": \"secrets/postgresql-password\"}"));
        assertEquals(new GsonBuilder().create().toJson(before), new GsonBuilder().create().toJson(written));
    }

    @Test
    void refusesAFileOfANewerVersion() throws Exception {
        Path dataDirectory = Files.createTempDirectory("replay-config-loader-newer-");
        Path configFile = dataDirectory.resolve("config.json");
        JsonObject root = JsonParser.parseString(FILE_BEFORE_VERSIONS).getAsJsonObject();
        root.addProperty("_version", 1);
        Files.writeString(configFile, root.toString());
        assertEquals("main", newLoader().load(dataDirectory).storage().active());

        root.addProperty("_version", 2);
        Files.writeString(configFile, root.toString());
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> newLoader().load(dataDirectory));
        assertEquals("_version: version 2 is newer than 1, the newest this version supports",
                failure.getMessage());
    }

    @Test
    void reportsEveryProblemAtOnce() throws Exception {
        Path dataDirectory = Files.createTempDirectory("replay-config-loader-problems-");
        Path configFile = dataDirectory.resolve("config.json");
        JsonObject root = JsonParser.parseString(FILE_BEFORE_VERSIONS).getAsJsonObject();
        root.getAsJsonObject("postgresql").addProperty("maximumPoolSize", "eight");
        root.getAsJsonObject("recording").addProperty("maxSegmentDuration", "PT0S");
        root.getAsJsonObject("playback").addProperty("workDirectory", "../outside");
        root.getAsJsonObject("storage").getAsJsonObject("stores").add("remote", JsonParser.parseString("""
                {"type": "sftp", "host": "storage.example.net", "username": "replay", "basePath": "/srv",
                 "knownHostsFile": "known_hosts", "password": {"env": "not a name"}}"""));
        root.getAsJsonObject("relay").add("token", secretIn("relay-token"));
        root.addProperty("colour", "purple");
        Files.writeString(configFile, root.toString());

        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> newLoader().load(dataDirectory));

        assertEquals("""
                config.json has 6 problems:
                - postgresql.maximumPoolSize: expected integer, got string
                - recording.maxSegmentDuration: must be positive
                - playback.workDirectory: must remain below the plugin data directory
                - colour: unknown field
                - relay.token: file secrets/relay-token does not exist in the plugin directory
                - storage.stores.remote.password.env: must be a valid environment name""", failure.getMessage());
    }

    @Test
    void loadsConfiguredShutdownTimeoutAndUsesDefaultForOlderFiles() throws Exception {
        Path dataDirectory = dev.voldechse.replayframework.runtime.ConfiguredRuntimeFixture.create("replay-config-loader-shutdown-");
        ReplayConfigurationLoader loader = newLoader();

        ReplayRuntimeConfiguration defaults = loader.load(dataDirectory);
        assertEquals(Duration.ofSeconds(30), defaults.shutdown().timeout());

        Path configFile = dataDirectory.resolve("config.json");
        JsonObject root = JsonParser.parseString(Files.readString(configFile)).getAsJsonObject();
        root.remove("shutdown");
        Files.writeString(configFile, new GsonBuilder().setPrettyPrinting().create().toJson(root));
        assertEquals(Duration.ofSeconds(30), loader.load(dataDirectory).shutdown().timeout());

        root.add("shutdown", new JsonObject());
        root.getAsJsonObject("shutdown").addProperty("timeout", "PT2S");
        Files.writeString(configFile, new GsonBuilder().setPrettyPrinting().create().toJson(root));
        assertEquals(Duration.ofSeconds(2), loader.load(dataDirectory).shutdown().timeout());
    }

    @Test
    void rejectsInvalidShutdownTimeoutConfiguration() throws Exception {
        Path dataDirectory = dev.voldechse.replayframework.runtime.ConfiguredRuntimeFixture.create("replay-config-loader-invalid-shutdown-");
        ReplayConfigurationLoader loader = newLoader();
        loader.load(dataDirectory);
        Path configFile = dataDirectory.resolve("config.json");
        JsonObject root = JsonParser.parseString(Files.readString(configFile)).getAsJsonObject();
        JsonObject shutdown = root.getAsJsonObject("shutdown");

        shutdown.addProperty("timeout", "PT0S");
        Files.writeString(configFile, new GsonBuilder().setPrettyPrinting().create().toJson(root));
        assertThrows(IllegalArgumentException.class, () -> loader.load(dataDirectory));

        shutdown.addProperty("timeout", "-PT1S");
        Files.writeString(configFile, new GsonBuilder().setPrettyPrinting().create().toJson(root));
        assertThrows(IllegalArgumentException.class, () -> loader.load(dataDirectory));

        shutdown.addProperty("timeout", "PT1S");
        shutdown.addProperty("unexpected", true);
        Files.writeString(configFile, new GsonBuilder().setPrettyPrinting().create().toJson(root));
        assertThrows(IllegalArgumentException.class, () -> loader.load(dataDirectory));
    }

    @Test
    void publishesReportsToFilesUnlessAStoreIsConfigured() throws Exception {
        Path dataDirectory = dev.voldechse.replayframework.runtime.ConfiguredRuntimeFixture.create("replay-config-loader-reports-");
        ReplayConfigurationLoader loader = newLoader();
        assertEquals(ReplayRuntimeConfiguration.DiagnosticsSettings.FILES, loader.load(dataDirectory).diagnostics());

        Path configFile = dataDirectory.resolve("config.json");
        JsonObject root = JsonParser.parseString(Files.readString(configFile)).getAsJsonObject();
        root.remove("diagnostics");
        Files.writeString(configFile, new GsonBuilder().create().toJson(root));
        assertEquals(ReplayRuntimeConfiguration.DiagnosticsSettings.FILES, loader.load(dataDirectory).diagnostics());

        JsonObject reports = new JsonObject();
        reports.addProperty("publisher", "BYTEBIN");
        root.add("diagnostics", reports);
        root.addProperty("viewerUrl", "https://viewer.example");
        Files.writeString(configFile, new GsonBuilder().create().toJson(root));
        assertThrows(IllegalArgumentException.class, () -> loader.load(dataDirectory));

        reports.addProperty("bytebinUrl", "ftp://store.example");
        Files.writeString(configFile, new GsonBuilder().create().toJson(root));
        assertThrows(IllegalArgumentException.class, () -> loader.load(dataDirectory));

        reports.addProperty("bytebinUrl", "http://bytebin:8080");
        Files.writeString(configFile, new GsonBuilder().create().toJson(root));
        assertEquals(
                ReplayRuntimeConfiguration.ReportPublisherType.BYTEBIN,
                loader.load(dataDirectory).diagnostics().publisher());
        assertFalse(loader.load(dataDirectory).diagnostics().inspector().enabled());

        root.addProperty("viewerUrl", "");
        Files.writeString(configFile, new GsonBuilder().create().toJson(root));
        assertThrows(IllegalArgumentException.class, () -> loader.load(dataDirectory));
        root.addProperty("viewerUrl", "https://viewer.example");

        JsonObject inspector = new JsonObject();
        inspector.addProperty("enabled", true);
        inspector.addProperty("idleTimeout", "PT5M");
        reports.add("inspector", inspector);
        JsonObject relay = new JsonObject();
        Path token = dataDirectory.resolve("secrets").resolve("relay-token");
        Files.writeString(token, "short");
        relay.add("token", secretIn("relay-token"));
        root.add("relay", relay);
        Files.writeString(configFile, new GsonBuilder().create().toJson(root));
        assertEquals("relay.token: needs at least 16 characters", assertThrows(
                IllegalArgumentException.class, () -> loader.load(dataDirectory)).getMessage());

        Files.writeString(token, "a-token-of-the-servers");
        relay.addProperty("url", "ws://viewer:8080");
        Files.writeString(configFile, new GsonBuilder().create().toJson(root));
        ReplayRuntimeConfiguration relayed = loader.load(dataDirectory);
        assertTrue(relayed.diagnostics().inspector().enabled());
        assertEquals(java.time.Duration.ofMinutes(5), relayed.diagnostics().inspector().idleTimeout());
        assertEquals(java.net.URI.create("ws://viewer:8080"), relayed.viewer().relayUrl().orElseThrow());
        assertEquals("a-token-of-the-servers", relayed.viewer().relayToken().orElseThrow().read(dataDirectory));

        reports.addProperty("publisher", "FILE");
        root.remove("viewerUrl");
        Files.writeString(configFile, new GsonBuilder().create().toJson(root));
        assertThrows(IllegalArgumentException.class, () -> loader.load(dataDirectory));
    }

    @Test
    void theEditorIsOffUnlessConfigured() throws Exception {
        Path dataDirectory = dev.voldechse.replayframework.runtime.ConfiguredRuntimeFixture.create("replay-config-loader-editor-");
        ReplayConfigurationLoader loader = newLoader();
        assertFalse(loader.load(dataDirectory).editor().enabled());
        Path configFile = dataDirectory.resolve("config.json");
        JsonObject root = JsonParser.parseString(Files.readString(configFile)).getAsJsonObject();

        root.remove("editor");
        Files.writeString(configFile, new GsonBuilder().create().toJson(root));
        assertFalse(loader.load(dataDirectory).editor().enabled());

        JsonObject editor = new JsonObject();
        editor.addProperty("enabled", true);
        editor.addProperty("idleTimeout", "PT5M");
        root.add("editor", editor);
        Files.writeString(configFile, new GsonBuilder().create().toJson(root));
        assertTrue(loader.load(dataDirectory).editor().enabled());
        assertEquals(java.time.Duration.ofMinutes(5), loader.load(dataDirectory).editor().idleTimeout());

        editor.addProperty("unknown", 1);
        Files.writeString(configFile, new GsonBuilder().create().toJson(root));
        assertThrows(IllegalArgumentException.class, () -> loader.load(dataDirectory));
    }

    @Test
    void refusesASecretWrittenIntoTheFileWithoutRepeatingIt() {
        String expected = "postgresql.password: must name where the secret is kept, "
                + "{\"env\": \"NAME\"} or {\"file\": \"secrets/name\"}";
        assertEquals(expected, problemOf(root -> root.getAsJsonObject("postgresql")
                .addProperty("password", "in-plain-sight")));
        String url = problemOf(root -> root.getAsJsonObject("postgresql")
                .addProperty("jdbcUrl", "jdbc:postgresql://127.0.0.1/replay?ssl=true&sslpassword=in-plain-sight"));
        assertEquals("postgresql: jdbcUrl must not contain a password", url);
    }

    @Test
    void takesOnlyAViewerWhoseBrowsersCanDecrypt() throws Exception {
        for (String address : List.of("https://viewer.example", "http://localhost:8080", "http://127.0.0.1:8080",
                "http://[::1]:8080", "http://viewer.localhost")) {
            assertEquals(address, load(root -> root.addProperty("viewerUrl", address))
                    .viewer().url().orElseThrow().toString());
        }
        for (String address : List.of("http://viewer.example", "http://192.168.1.20:8080",
                "http://127.0.0.1.example")) {
            assertEquals("viewerUrl must be an https address; over http, browsers decrypt on localhost only",
                    problemOf(root -> root.addProperty("viewerUrl", address)));
        }
    }

    private static JsonObject secretIn(String file) {
        JsonObject secret = new JsonObject();
        secret.addProperty("file", "secrets/" + file);
        return secret;
    }

    private static String problemOf(Consumer<JsonObject> change) {
        return assertThrows(IllegalArgumentException.class, () -> load(change)).getMessage();
    }

    private static ReplayRuntimeConfiguration load(Consumer<JsonObject> change) throws Exception {
        Path dataDirectory = Files.createTempDirectory("replay-config-loader-change-");
        JsonObject root = JsonParser.parseString(FILE_BEFORE_VERSIONS).getAsJsonObject();
        change.accept(root);
        Files.writeString(dataDirectory.resolve("config.json"), root.toString());
        return newLoader().load(dataDirectory);
    }

    private static ReplayConfigurationLoader newLoader() {
        return dev.voldechse.replayframework.runtime.ConfiguredRuntimeFixture.loader();
    }
}
