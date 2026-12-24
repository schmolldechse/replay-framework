package dev.voldechse.replayframework.runtime.config;

import dev.voldechse.replayframework.api.document.Field;
import dev.voldechse.replayframework.api.document.codec.Codecs;
import dev.voldechse.replayframework.api.document.migration.Migrations;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.document.schema.Schema;
import dev.voldechse.replayframework.api.playback.PlaybackBufferOptions;
import dev.voldechse.replayframework.api.recording.RecordingOptions;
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
 * The schema of {@code config.json}.
 *
 * <p>Only values the operator has to decide are required, and only those are
 * written into a new file. Every other value has its default here. A default
 * changed by a later version then also applies to servers that already have a
 * file, and a new value never stops one from starting.
 *
 * <p>The settings of a store are defined by its storage provider.
 */
final class ConfigurationSchema {

    /** The version key: managed by the server, never set by hand. */
    static final String VERSION_KEY = "_version";

    /** Versions of the file. A file without version is version 1. */
    static final Migrations VERSIONS = Migrations.builder(1).key(VERSION_KEY).assumeWhenAbsent(1).build();

    private ConfigurationSchema() {
    }

    static final class Postgres {
        static final Field<String> JDBC_URL = Codecs.STRING.field("jdbcUrl");
        static final Field<String> USERNAME = Codecs.STRING.field("username");
        static final Field<Secret> PASSWORD = SECRET.field("password");
        static final Field<Integer> MINIMUM_IDLE =
                Codecs.INT.field("minimumIdle").withDefault(1);
        static final Field<Integer> MAXIMUM_POOL_SIZE =
                Codecs.INT.field("maximumPoolSize").withDefault(8);
        static final Field<Duration> CONNECTION_TIMEOUT =
                POSITIVE_DURATION.field("connectionTimeout").withDefault(Duration.ofSeconds(10));
        static final Field<Duration> VALIDATION_TIMEOUT =
                POSITIVE_DURATION.field("validationTimeout").withDefault(Duration.ofSeconds(5));
        static final Field<Duration> IDLE_TIMEOUT =
                POSITIVE_DURATION.field("idleTimeout").withDefault(Duration.ofMinutes(5));
        static final Field<Duration> MAX_LIFETIME =
                POSITIVE_DURATION.field("maxLifetime").withDefault(Duration.ofMinutes(30));
        static final Field<Duration> SOCKET_TIMEOUT =
                POSITIVE_DURATION.field("socketTimeout").withDefault(Duration.ofSeconds(30));
        static final Field<Duration> STATEMENT_TIMEOUT =
                POSITIVE_DURATION.field("statementTimeout").withDefault(Duration.ofSeconds(20));

        static final Schema SCHEMA = Schema.builder().strict().fields(List.of(
                JDBC_URL, USERNAME, PASSWORD, MINIMUM_IDLE, MAXIMUM_POOL_SIZE, CONNECTION_TIMEOUT,
                VALIDATION_TIMEOUT, IDLE_TIMEOUT, MAX_LIFETIME, SOCKET_TIMEOUT, STATEMENT_TIMEOUT)).build();

        private Postgres() {
        }
    }

    /** {@code storage}. The loader checks each store against the schema of the provider its {@code type} selects. */
    static final class Storage {
        static final String TYPE = "type";

        static final Field<String> ACTIVE = Codecs.STRING.field("active");
        static final Field<Map<String, Document>> STORES = Codecs.mapOf(Codecs.DOCUMENT).field("stores");

        static final Schema SCHEMA = Schema.builder().strict().fields(List.of(ACTIVE, STORES)).build();

        private Storage() {
        }
    }

    static final class Recording {
        static final Field<Path> WORKSPACE_ROOT =
                RELATIVE_PATH.field("workspaceRoot").withDefault(Path.of("replay-work"));
        static final Field<Long> MAX_SEGMENT_BYTES = Codecs.LONG.field("maxSegmentBytes").withDefault(67_108_864L);
        static final Field<Duration> MAX_SEGMENT_DURATION =
                POSITIVE_DURATION.field("maxSegmentDuration").withDefault(Duration.ofSeconds(30));
        static final Field<Duration> CHECKPOINT_INTERVAL = POSITIVE_DURATION.field("checkpointInterval")
                .withDefault(RecordingOptions.defaults().checkpointInterval());
        static final Field<Long> MAX_QUEUE_BYTES = Codecs.LONG.field("maxQueueBytes").withDefault(33_554_432L);
        static final Field<Duration> CHECKPOINT_TICK_BUDGET =
                POSITIVE_DURATION.field("checkpointTickBudget").withDefault(Duration.ofMillis(2));
        static final Field<Duration> KEEP_FAILED_WORK =
                POSITIVE_DURATION.field("keepFailedWork").withDefault(Duration.ofDays(7));
        static final Field<Duration> PUBLISH_RETRY_WINDOW =
                POSITIVE_DURATION.field("publishRetryWindow").withDefault(Duration.ofHours(24));

        static final Schema SCHEMA = Schema.builder().strict().fields(List.of(
                WORKSPACE_ROOT, MAX_SEGMENT_BYTES, MAX_SEGMENT_DURATION, CHECKPOINT_INTERVAL,
                CHECKPOINT_TICK_BUDGET, MAX_QUEUE_BYTES, KEEP_FAILED_WORK, PUBLISH_RETRY_WINDOW)).build();

        private Recording() {
        }
    }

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

    static final class Playback {
        private static final PlaybackBufferOptions DEFAULTS = PlaybackBufferOptions.builder().build();

        static final Field<Path> WORK_DIRECTORY =
                RELATIVE_PATH.field("workDirectory").withDefault(Path.of("playback-work"));
        static final Field<Path> CACHE_ROOT =
                RELATIVE_PATH.field("cacheRoot").withDefault(Path.of("playback-cache"));
        static final Field<Long> CACHE_MAX_BYTES = Codecs.LONG.field("cacheMaxBytes").withDefault(2_147_483_648L);
        static final Field<Duration> PRELOAD_AHEAD =
                POSITIVE_DURATION.field("preloadAhead").withDefault(DEFAULTS.preloadAhead());
        static final Field<Duration> RETAIN_BEHIND =
                POSITIVE_DURATION.field("retainBehind").withDefault(DEFAULTS.retainBehind());
        static final Field<Duration> MINIMUM_RESUME_BUFFER =
                POSITIVE_DURATION.field("minimumResumeBuffer").withDefault(DEFAULTS.minimumResumeBuffer());
        static final Field<Duration> MAXIMUM_OUTBOUND_DELAY =
                POSITIVE_DURATION.field("maximumOutboundDelay").withDefault(DEFAULTS.maximumOutboundDelay());
        static final Field<Long> MEMORY_BUDGET_BYTES =
                Codecs.LONG.field("memoryBudgetBytes").withDefault(DEFAULTS.memoryBudgetBytes());
        static final Field<Integer> MAX_PARALLEL_FETCHES =
                Codecs.INT.field("maxParallelFetches").withDefault(DEFAULTS.maxParallelFetches());

        static final Schema SCHEMA = Schema.builder().strict()
                .fields(List.of(WORK_DIRECTORY, CACHE_ROOT, CACHE_MAX_BYTES, PRELOAD_AHEAD, RETAIN_BEHIND,
                        MINIMUM_RESUME_BUFFER, MAXIMUM_OUTBOUND_DELAY, MEMORY_BUDGET_BYTES, MAX_PARALLEL_FETCHES))
                .section("diagnostics", PlaybackDiagnostics.SCHEMA)
                .build();

        private Playback() {
        }
    }

    static final class Shutdown {
        static final Field<Duration> TIMEOUT = POSITIVE_DURATION.field("timeout").withDefault(Duration.ofSeconds(30));

        static final Schema SCHEMA = Schema.builder().strict().field(TIMEOUT).build();

        private Shutdown() {
        }
    }

    static final class Inspector {
        static final Field<Boolean> ENABLED = Codecs.BOOLEAN.field("enabled")
                .withDefault(ReplayRuntimeConfiguration.InspectorSettings.OFF.enabled());
        static final Field<Duration> IDLE_TIMEOUT = POSITIVE_DURATION.field("idleTimeout")
                .withDefault(ReplayRuntimeConfiguration.InspectorSettings.OFF.idleTimeout());

        static final Schema SCHEMA = Schema.builder().strict().fields(List.of(ENABLED, IDLE_TIMEOUT)).build();

        private Inspector() {
        }
    }

    /** {@code diagnostics}: publishing of reports. */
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

    static final class Relay {
        static final Field<Optional<URI>> URL = OPTIONAL_URI.field("url").withDefault(Optional.empty());
        static final Field<Optional<Secret>> TOKEN = OPTIONAL_SECRET.field("token").withDefault(Optional.empty());

        static final Schema SCHEMA = Schema.builder().strict().fields(List.of(URL, TOKEN)).build();

        private Relay() {
        }
    }

    /** {@code editor}: editing metadata from a browser. */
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

        private Root() {
        }
    }

    /** {@return the file written when none exists, with the values the operator has to decide} */
    static Document template() {
        return Document.builder()
                .put(Root.VERSION, VERSIONS.current())
                .put("postgresql", Document.builder()
                        .put(Postgres.JDBC_URL, "jdbc:postgresql://127.0.0.1:5432/replay")
                        .put(Postgres.USERNAME, "replay")
                        .put(Postgres.PASSWORD, new Secret.InFile(Path.of("secrets", "postgresql-password")))
                        .build())
                .put("storage", Document.builder()
                        .put(Storage.ACTIVE, "main")
                        .put(Storage.STORES, Map.of("main", Document.builder()
                                .put(Storage.TYPE, "local")
                                .put("root", "replay-storage")
                                .build()))
                        .build())
                .build();
    }
}
