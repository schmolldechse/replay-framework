package dev.voldechse.replayframework.runtime.config;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReplayConfigurationLoaderTest {

    @Test
    void createsSafeLocalDefaultsOnFirstLoadAndKeepsExistingSelection() throws Exception {
        Path dataDirectory = dev.voldechse.replayframework.runtime.ConfiguredRuntimeFixture.create("replay-config-loader-");
        ReplayConfigurationLoader loader = newLoader();

        ReplayRuntimeConfiguration first = loader.load(dataDirectory);
        Path configFile = dataDirectory.resolve("config.json");
        assertFalse(Files.notExists(configFile));
        assertEquals(ReplayRuntimeConfiguration.StorageType.LOCAL, first.storage().backend());
        assertFalse(first.toString().contains("REPLAY_DATABASE_PASSWORD"));

        String customized = Files.readString(configFile).replace("\"LOCAL\"", "\"S3\"");
        Files.writeString(configFile, customized);
        ReplayRuntimeConfiguration second = loader.load(dataDirectory);

        assertEquals(ReplayRuntimeConfiguration.StorageType.S3, second.storage().backend());
        assertEquals(customized, Files.readString(configFile));
    }

    @Test
    void rejectsUnknownStorageBackendBeforeRuntimeComposition() throws Exception {
        Path dataDirectory = dev.voldechse.replayframework.runtime.ConfiguredRuntimeFixture.create("replay-config-loader-invalid-");
        ReplayConfigurationLoader loader = newLoader();
        loader.load(dataDirectory);
        Path configFile = dataDirectory.resolve("config.json");
        Files.writeString(
                configFile,
                Files.readString(configFile).replace("\"LOCAL\"", "\"NOT_A_BACKEND\""));

        IllegalArgumentException failure = assertThrows(
                IllegalArgumentException.class,
                () -> loader.load(dataDirectory));
        assertEquals("storage.backend: expected one of [LOCAL, S3, SFTP], got \"NOT_A_BACKEND\"",
                failure.getMessage());
    }

    /** The default file as the loader wrote it before the document kit, password filled in. */
    private static final String FILE_BEFORE_VERSIONS = """
            {
              "postgresql": {
                "jdbcUrl": "jdbc:postgresql://127.0.0.1:5432/replay",
                "username": "replay",
                "password": "secret",
                "minimumIdle": 1,
                "maximumPoolSize": 8,
                "connectionTimeout": "PT10S",
                "validationTimeout": "PT5S",
                "idleTimeout": "PT5M",
                "maxLifetime": "PT30M",
                "socketTimeout": "PT30S",
                "statementTimeout": "PT20S",
                "databaseParallelism": 4,
                "databaseQueueCapacity": 256
              },
              "storage": {
                "backend": "LOCAL",
                "local": {
                  "root": "replay-storage"
                },
                "s3": {
                  "bucket": "",
                  "prefix": "",
                  "region": "eu-central-1",
                  "endpointOverride": "",
                  "pathStyleAccessEnabled": false,
                  "credentialProvider": "DEFAULT_CHAIN",
                  "profileName": "",
                  "maxAttempts": 3,
                  "baseBackoff": "PT0.1S",
                  "maxBackoff": "PT2S"
                },
                "sftp": {
                  "host": "",
                  "port": 22,
                  "username": "",
                  "basePath": "",
                  "knownHostsFile": "",
                  "authentication": "SSH_AGENT",
                  "privateKeyFile": "",
                  "passwordEnv": "",
                  "privateKeyPassphraseEnv": "",
                  "poolSize": 4,
                  "acquireTimeout": "PT5S",
                  "connectTimeout": "PT10S",
                  "operationTimeout": "PT30S",
                  "closeTimeout": "PT10S",
                  "maxAttempts": 3,
                  "baseBackoff": "PT0.1S",
                  "maxBackoff": "PT2S"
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
                "token": ""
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

        assertEquals(ReplayRuntimeConfiguration.StorageType.LOCAL, configuration.storage().backend());
        assertEquals(dataDirectory.toAbsolutePath().resolve("replay-storage").normalize(),
                configuration.storage().localRoot());
        assertEquals(Duration.ofSeconds(1), configuration.playback().maximumOutboundDelay());
        assertEquals(Duration.ofMillis(250), configuration.playback().diagnostics().slowLoadThreshold());
        assertEquals(256, configuration.postgresql().databaseQueueCapacity());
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
        before.getAsJsonObject("postgresql").addProperty("password", "");
        assertEquals(new GsonBuilder().create().toJson(before), new GsonBuilder().create().toJson(written));
    }

    @Test
    void refusesAFileOfANewerVersion() throws Exception {
        Path dataDirectory = Files.createTempDirectory("replay-config-loader-newer-");
        Path configFile = dataDirectory.resolve("config.json");
        JsonObject root = JsonParser.parseString(FILE_BEFORE_VERSIONS).getAsJsonObject();
        root.addProperty("_version", 1);
        Files.writeString(configFile, root.toString());
        assertEquals(ReplayRuntimeConfiguration.StorageType.LOCAL,
                newLoader().load(dataDirectory).storage().backend());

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
        root.getAsJsonObject("storage").addProperty("backend", "SFTP");
        root.getAsJsonObject("storage").getAsJsonObject("sftp").addProperty("passwordEnv", "not a name");
        root.addProperty("colour", "purple");
        Files.writeString(configFile, root.toString());

        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> newLoader().load(dataDirectory));

        assertEquals("""
                config.json has 5 problems:
                - postgresql.maximumPoolSize: expected integer, got string
                - recording.maxSegmentDuration: must be positive
                - playback.workDirectory: must remain below the plugin data directory
                - colour: unknown field
                - storage.sftp.passwordEnv: must be a valid environment name""", failure.getMessage());
    }

    @Test
    void ignoresMalformedUnselectedBackendSections() throws Exception {
        Path dataDirectory = dev.voldechse.replayframework.runtime.ConfiguredRuntimeFixture.create("replay-config-loader-unselected-");
        ReplayConfigurationLoader loader = newLoader();
        loader.load(dataDirectory);
        Path configFile = dataDirectory.resolve("config.json");
        JsonObject root = JsonParser.parseString(Files.readString(configFile)).getAsJsonObject();
        root.getAsJsonObject("storage").add("s3", new JsonArray());
        Files.writeString(configFile, new GsonBuilder().setPrettyPrinting().create().toJson(root));

        assertEquals(
                ReplayRuntimeConfiguration.StorageType.LOCAL,
                loader.load(dataDirectory).storage().backend());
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
        relay.addProperty("token", "short");
        root.add("relay", relay);
        Files.writeString(configFile, new GsonBuilder().create().toJson(root));
        assertThrows(IllegalArgumentException.class, () -> loader.load(dataDirectory));

        relay.addProperty("token", "a-token-of-the-servers");
        relay.addProperty("url", "ws://viewer:8080");
        Files.writeString(configFile, new GsonBuilder().create().toJson(root));
        ReplayRuntimeConfiguration relayed = loader.load(dataDirectory);
        assertTrue(relayed.diagnostics().inspector().enabled());
        assertEquals(java.time.Duration.ofMinutes(5), relayed.diagnostics().inspector().idleTimeout());
        assertEquals(java.net.URI.create("ws://viewer:8080"), relayed.viewer().relayUrl().orElseThrow());
        assertFalse(relayed.viewer().toString().contains("a-token-of-the-servers"));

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

    private static ReplayConfigurationLoader newLoader() {
        return new ReplayConfigurationLoader();
    }
}
