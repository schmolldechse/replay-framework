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
        assertEquals("storage.backend must be one of LOCAL, S3, SFTP", failure.getMessage());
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
        return new ReplayConfigurationLoader(new GsonBuilder().create());
    }
}
