package dev.voldechse.replayframework.runtime.config;

import dev.voldechse.replayframework.api.document.Field;
import dev.voldechse.replayframework.api.document.codec.Codecs;
import dev.voldechse.replayframework.api.document.migration.Migrations;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.document.schema.Schema;
import dev.voldechse.replayframework.core.playback.metrics.PlaybackDiagnosticsSettings;
import dev.voldechse.replayframework.storage.provider.Secret;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static dev.voldechse.replayframework.storage.provider.SettingCodecs.OPTIONAL_SECRET;
import static dev.voldechse.replayframework.storage.provider.SettingCodecs.OPTIONAL_URI;
import static dev.voldechse.replayframework.storage.provider.SettingCodecs.POSITIVE_DURATION;
import static dev.voldechse.replayframework.storage.provider.SettingCodecs.RELATIVE_PATH;
import static dev.voldechse.replayframework.storage.provider.SettingCodecs.SECRET;

/**
 * The shape of {@code config.json}: one schema per section, the defaults of
 * optional values, and the example values of required ones that only the
 * generated file contains.
 *
 * <p>What a store can be configured with is known to its storage provider and
 * not listed here.</p>
 */
final class ConfigurationSchema {

    /** The version key: managed by the server, never set by hand. */
    static final String VERSION_KEY = "_version";

    /** Versions of the file; a file without version is version 1. */
    static final Migrations VERSIONS = Migrations.builder(1).key(VERSION_KEY).assumeWhenAbsent(1).build();

    private ConfigurationSchema() {
    }

    /** {@code postgresql}; every value is required. */
    static final class Postgres {
        static final Field<String> JDBC_URL = Codecs.STRING.field("jdbcUrl");
        static final Field<String> USERNAME = Codecs.STRING.field("username");
        static final Field<Secret> PASSWORD = SECRET.field("password");
        static final Field<Integer> MINIMUM_IDLE = Codecs.INT.field("minimumIdle");
        static final Field<Integer> MAXIMUM_POOL_SIZE = Codecs.INT.field("maximumPoolSize");
        static final Field<Duration> CONNECTION_TIMEOUT = POSITIVE_DURATION.field("connectionTimeout");
        static final Field<Duration> VALIDATION_TIMEOUT = POSITIVE_DURATION.field("validationTimeout");
        static final Field<Duration> IDLE_TIMEOUT = POSITIVE_DURATION.field("idleTimeout");
        static final Field<Duration> MAX_LIFETIME = POSITIVE_DURATION.field("maxLifetime");
        static final Field<Duration> SOCKET_TIMEOUT = POSITIVE_DURATION.field("socketTimeout");
        static final Field<Duration> STATEMENT_TIMEOUT = POSITIVE_DURATION.field("statementTimeout");

        static final Schema SCHEMA = Schema.builder().strict().fields(List.of(
                JDBC_URL, USERNAME, PASSWORD, MINIMUM_IDLE, MAXIMUM_POOL_SIZE, CONNECTION_TIMEOUT,
                VALIDATION_TIMEOUT, IDLE_TIMEOUT, MAX_LIFETIME, SOCKET_TIMEOUT, STATEMENT_TIMEOUT)).build();

        static final Document EXAMPLE = Document.builder()
                .put(JDBC_URL, "jdbc:postgresql://127.0.0.1:5432/replay")
                .put(USERNAME, "replay")
                .put(PASSWORD, new Secret.InFile(Path.of("secrets", "postgresql-password")))
                .put(MINIMUM_IDLE, 1)
                .put(MAXIMUM_POOL_SIZE, 8)
                .put(CONNECTION_TIMEOUT, Duration.ofSeconds(10))
                .put(VALIDATION_TIMEOUT, Duration.ofSeconds(5))
                .put(IDLE_TIMEOUT, Duration.ofMinutes(5))
                .put(MAX_LIFETIME, Duration.ofMinutes(30))
                .put(SOCKET_TIMEOUT, Duration.ofSeconds(30))
                .put(STATEMENT_TIMEOUT, Duration.ofSeconds(20))
                .build();

        private Postgres() {
        }
    }

    /**
     * {@code storage}. A store is a plain object here; the loader checks it
     * against the schema of the provider its {@code type} selects.
     */
    static final class Storage {
        static final String TYPE = "type";

        static final Field<String> ACTIVE = Codecs.STRING.field("active");
        static final Field<Map<String, Document>> STORES = Codecs.mapOf(Codecs.DOCUMENT).field("stores");

        static final Schema SCHEMA = Schema.builder().strict().fields(List.of(ACTIVE, STORES)).build();

        static final Document EXAMPLE = Document.builder()
                .put(ACTIVE, "main")
                .put(STORES, Map.of("main", Document.builder()
                        .put(TYPE, "local")
                        .put("root", "replay-storage")
                        .build()))
                .build();

        private Storage() {
        }
    }

    /** {@code recording}; every value is required. */
    static final class Recording {
        static final Field<Path> WORKSPACE_ROOT = RELATIVE_PATH.field("workspaceRoot");
        static final Field<Long> MAX_SEGMENT_BYTES = Codecs.LONG.field("maxSegmentBytes");
        static final Field<Duration> MAX_SEGMENT_DURATION = POSITIVE_DURATION.field("maxSegmentDuration");
        static final Field<Duration> CHECKPOINT_INTERVAL = POSITIVE_DURATION.field("checkpointInterval");
        static final Field<Long> MAX_QUEUE_BYTES = Codecs.LONG.field("maxQueueBytes");
        static final Field<Duration> CHECKPOINT_TICK_BUDGET =
                POSITIVE_DURATION.field("checkpointTickBudget").withDefault(Duration.ofMillis(2));
        static final Field<Duration> KEEP_FAILED_WORK =
                POSITIVE_DURATION.field("keepFailedWork").withDefault(Duration.ofDays(7));
        static final Field<Duration> PUBLISH_RETRY_WINDOW =
                POSITIVE_DURATION.field("publishRetryWindow").withDefault(Duration.ofHours(24));

        static final Schema SCHEMA = Schema.builder().strict().fields(List.of(
                WORKSPACE_ROOT, MAX_SEGMENT_BYTES, MAX_SEGMENT_DURATION, CHECKPOINT_INTERVAL,
                CHECKPOINT_TICK_BUDGET, MAX_QUEUE_BYTES, KEEP_FAILED_WORK, PUBLISH_RETRY_WINDOW)).build();

        static final Document EXAMPLE = Document.builder()
                .put(WORKSPACE_ROOT, Path.of("replay-work"))
                .put(MAX_SEGMENT_BYTES, 67_108_864L)
                .put(MAX_SEGMENT_DURATION, Duration.ofSeconds(30))
                .put(CHECKPOINT_INTERVAL, Duration.ofSeconds(30))
                .put(CHECKPOINT_TICK_BUDGET, Duration.ofMillis(2))
                .put(MAX_QUEUE_BYTES, 33_554_432L)
                .put(KEEP_FAILED_WORK, Duration.ofDays(7))
                .put(PUBLISH_RETRY_WINDOW, Duration.ofHours(24))
                .build();

        private Recording() {
        }
    }

    /** {@code playback.diagnostics}; every value is optional. */
    static final class PlaybackDiagnostics {
        private static final PlaybackDiagnosticsSettings DEFAULTS = PlaybackDiagnosticsSettings.DEFAULTS;

        static final Field<Duration> STALL_THRESHOLD =
                POSITIVE_DURATION.field("stallThreshold").withDefault(DEFAULTS.stallThreshold());
        static final Field<Duration> SLOW_LOAD_THRESHOLD =
                POSITIVE_DURATION.field("slowLoadThreshold").withDefault(DEFAULTS.slowLoadThreshold());
        static final Field<Duration> RELOAD_WINDOW =
                POSITIVE_DURATION.field("reloadWindow").withDefault(DEFAULTS.reloadWindow());
        static final Field<Boolean> LOG_ALERTS =
                Codecs.BOOLEAN.field("logAlerts").withDefault(DEFAULTS.logAlerts());
        static final Field<Boolean> LOG_ON_CLOSE =
                Codecs.BOOLEAN.field("logOnClose").withDefault(DEFAULTS.logOnClose());

        static final Schema SCHEMA = Schema.builder().strict()
                .fields(List.of(STALL_THRESHOLD, SLOW_LOAD_THRESHOLD, RELOAD_WINDOW, LOG_ALERTS, LOG_ON_CLOSE)).build();

        private PlaybackDiagnostics() {
        }
    }

    /** {@code playback}; every value except the diagnostics is required. */
    static final class Playback {
        static final Field<Path> WORK_DIRECTORY = RELATIVE_PATH.field("workDirectory");
        static final Field<Path> CACHE_ROOT = RELATIVE_PATH.field("cacheRoot");
        static final Field<Long> CACHE_MAX_BYTES = Codecs.LONG.field("cacheMaxBytes");
        static final Field<Duration> PRELOAD_AHEAD = POSITIVE_DURATION.field("preloadAhead");
        static final Field<Duration> RETAIN_BEHIND = POSITIVE_DURATION.field("retainBehind");
        static final Field<Duration> MINIMUM_RESUME_BUFFER = POSITIVE_DURATION.field("minimumResumeBuffer");
        static final Field<Duration> MAXIMUM_OUTBOUND_DELAY = POSITIVE_DURATION.field("maximumOutboundDelay");
        static final Field<Long> MEMORY_BUDGET_BYTES = Codecs.LONG.field("memoryBudgetBytes");
        static final Field<Long> DISK_BUDGET_BYTES = Codecs.LONG.field("diskBudgetBytes");
        static final Field<Integer> MAX_PARALLEL_FETCHES = Codecs.INT.field("maxParallelFetches");

        static final Schema SCHEMA = Schema.builder().strict()
                .fields(List.of(WORK_DIRECTORY, CACHE_ROOT, CACHE_MAX_BYTES, PRELOAD_AHEAD, RETAIN_BEHIND,
                        MINIMUM_RESUME_BUFFER, MAXIMUM_OUTBOUND_DELAY, MEMORY_BUDGET_BYTES, DISK_BUDGET_BYTES, MAX_PARALLEL_FETCHES))
                .section("diagnostics", PlaybackDiagnostics.SCHEMA)
                .build();

        static final Document EXAMPLE = Document.builder()
                .put(WORK_DIRECTORY, Path.of("playback-work"))
                .put(CACHE_ROOT, Path.of("playback-cache"))
                .put(CACHE_MAX_BYTES, 2_147_483_648L)
                .put(PRELOAD_AHEAD, Duration.ofSeconds(30))
                .put(RETAIN_BEHIND, Duration.ofSeconds(30))
                .put(MINIMUM_RESUME_BUFFER, Duration.ofSeconds(3))
                .put(MAXIMUM_OUTBOUND_DELAY, Duration.ofSeconds(1))
                .put(MEMORY_BUDGET_BYTES, 536_870_912L)
                .put(DISK_BUDGET_BYTES, 2_147_483_648L)
                .put(MAX_PARALLEL_FETCHES, 4)
                .build();

        private Playback() {
        }
    }

    /** {@code shutdown}; optional. */
    static final class Shutdown {
        static final Field<Duration> TIMEOUT = POSITIVE_DURATION.field("timeout").withDefault(Duration.ofSeconds(30));

        static final Schema SCHEMA = Schema.builder().strict().field(TIMEOUT).build();

        private Shutdown() {
        }
    }

    /** {@code diagnostics.inspector}; optional. */
    static final class Inspector {
        static final Field<Boolean> ENABLED = Codecs.BOOLEAN.field("enabled")
                .withDefault(ReplayRuntimeConfiguration.InspectorSettings.OFF.enabled());
        static final Field<Duration> IDLE_TIMEOUT = POSITIVE_DURATION.field("idleTimeout")
                .withDefault(ReplayRuntimeConfiguration.InspectorSettings.OFF.idleTimeout());

        static final Schema SCHEMA = Schema.builder().strict().fields(List.of(ENABLED, IDLE_TIMEOUT)).build();

        private Inspector() {
        }
    }

    /** {@code diagnostics}: publishing of reports; optional. */
    static final class Diagnostics {
        static final Field<ReplayRuntimeConfiguration.ReportPublisherType> PUBLISHER =
                Codecs.enumOf(ReplayRuntimeConfiguration.ReportPublisherType.class).field("publisher")
                        .withDefault(ReplayRuntimeConfiguration.ReportPublisherType.FILE);
        static final Field<Optional<URI>> BYTEBIN_URL = OPTIONAL_URI.field("bytebinUrl").withDefault(Optional.empty());

        static final Schema SCHEMA = Schema.builder().strict()
                .fields(List.of(PUBLISHER, BYTEBIN_URL))
                .section("inspector", Inspector.SCHEMA)
                .build();

        private Diagnostics() {
        }
    }

    /** {@code relay}; optional. */
    static final class Relay {
        static final Field<Optional<URI>> URL = OPTIONAL_URI.field("url").withDefault(Optional.empty());
        static final Field<Optional<Secret>> TOKEN = OPTIONAL_SECRET.field("token").withDefault(Optional.empty());

        static final Schema SCHEMA = Schema.builder().strict().fields(List.of(URL, TOKEN)).build();

        private Relay() {
        }
    }

    /** {@code editor}: editing metadata from a browser; optional. */
    static final class Editor {
        static final Field<Boolean> ENABLED = Codecs.BOOLEAN.field("enabled")
                .withDefault(ReplayRuntimeConfiguration.EditorSettings.OFF.enabled());
        static final Field<Duration> IDLE_TIMEOUT = POSITIVE_DURATION.field("idleTimeout")
                .withDefault(ReplayRuntimeConfiguration.EditorSettings.OFF.idleTimeout());

        static final Schema SCHEMA = Schema.builder().strict().fields(List.of(ENABLED, IDLE_TIMEOUT)).build();

        private Editor() {
        }
    }

    /** The whole file. */
    static final class Root {
        static final Field<Integer> VERSION = Codecs.INT.field(VERSION_KEY).withDefault(VERSIONS.current());
        static final Field<Optional<URI>> VIEWER_URL = OPTIONAL_URI.field("viewerUrl").withDefault(Optional.empty());

        static final Schema SCHEMA = Schema.builder().strict()
                .fields(List.of(VERSION, VIEWER_URL))
                .section("postgresql", Postgres.SCHEMA)
                .section("storage", Storage.SCHEMA)
                .section("recording", Recording.SCHEMA)
                .section("playback", Playback.SCHEMA)
                .section("shutdown", Shutdown.SCHEMA)
                .section("diagnostics", Diagnostics.SCHEMA)
                .section("relay", Relay.SCHEMA)
                .section("editor", Editor.SCHEMA)
                .build();

        /** Keys in the order of the generated file. */
        private static final List<String> ORDER = List.of(VERSION_KEY, "postgresql", "storage", "recording",
                "playback", "shutdown", "diagnostics", "viewerUrl", "relay", "editor");

        private Root() {
        }
    }

    /** @return the file written when none exists: every default plus the example values */
    static Document template() {
        Document filled = Root.SCHEMA.withDefaults(Document.builder()
                .put("postgresql", Postgres.EXAMPLE)
                .put("storage", Storage.EXAMPLE)
                .put("recording", Recording.EXAMPLE)
                .put("playback", Playback.EXAMPLE)
                .build());
        Document.Builder ordered = Document.builder();
        for (String key : Root.ORDER) {
            filled.node(key).ifPresent(node -> ordered.put(key, node));
        }
        return ordered.build();
    }
}
