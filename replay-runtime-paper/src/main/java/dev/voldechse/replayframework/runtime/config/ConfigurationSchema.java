package dev.voldechse.replayframework.runtime.config;

import dev.voldechse.replayframework.api.document.Codec;
import dev.voldechse.replayframework.api.document.Field;
import dev.voldechse.replayframework.api.document.codec.Codecs;
import dev.voldechse.replayframework.api.document.migration.Migrations;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.document.node.Node;
import dev.voldechse.replayframework.api.document.schema.Schema;
import dev.voldechse.replayframework.core.playback.metrics.PlaybackDiagnosticsSettings;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

/**
 * The shape of {@code config.json}: one schema per section, the defaults of
 * optional values, and the example values of required ones that only the
 * generated file contains.
 *
 * <p>The backend sections {@code storage.s3} and {@code storage.sftp} are
 * checked only when selected, so a half-filled section of an unused backend
 * never stops the server.</p>
 */
final class ConfigurationSchema {

    /** The version key: managed by the server, never set by hand. */
    static final String VERSION_KEY = "_version";

    /** Versions of the file; a file without version is version 1. */
    static final Migrations VERSIONS = Migrations.builder(1).key(VERSION_KEY).assumeWhenAbsent(1).build();

    private ConfigurationSchema() {
    }

    // value codecs shared by the sections

    static final Codec<Duration> POSITIVE_DURATION =
            Codecs.DURATION.validate(value -> !value.isZero() && !value.isNegative(), "must be positive");

    static final Codec<Optional<String>> OPTIONAL_TEXT =
            Codecs.STRING.xmap(text -> text.isEmpty() ? Optional.empty() : Optional.of(text), value -> value.orElse(""));

    static final Codec<Optional<String>> ENVIRONMENT_NAME = OPTIONAL_TEXT.validate(
            name -> name.isEmpty() || name.get().matches("[A-Za-z_][A-Za-z0-9_]*"),
            "must be a valid environment name");

    static final Codec<Optional<URI>> OPTIONAL_URI = Codecs.STRING.xmap(
            text -> text.isEmpty() ? Optional.<URI>empty() : Optional.of(uri(text)),
            value -> value.map(URI::toString).orElse(""));

    /** A path below the plugin data directory, still unresolved. */
    static final Codec<Path> RELATIVE_PATH = Codecs.STRING.xmap(ConfigurationSchema::relative, Path::toString);

    static final Codec<Optional<Path>> OPTIONAL_RELATIVE_PATH = Codecs.STRING.xmap(
            text -> text.isEmpty() ? Optional.<Path>empty() : Optional.of(relative(text)),
            value -> value.map(Path::toString).orElse(""));

    private static URI uri(String text) {
        try {
            return URI.create(text);
        } catch (IllegalArgumentException invalid) {
            throw new IllegalArgumentException("must be a valid URI", invalid);
        }
    }

    private static Path relative(String text) {
        if (text.isBlank()) {
            throw new IllegalArgumentException("must not be blank");
        }
        Path path = Path.of(text);
        if (path.isAbsolute() || path.getRoot() != null) {
            throw new IllegalArgumentException("must be relative to the plugin data directory");
        }
        Path normalized = path.normalize();
        if (normalized.getNameCount() > 0 && normalized.getName(0).toString().equals("..")) {
            throw new IllegalArgumentException("must remain below the plugin data directory");
        }
        return path;
    }

    /** {@code postgresql}; every value is required. */
    static final class Postgres {
        static final Field<String> JDBC_URL = Codecs.STRING.field("jdbcUrl");
        static final Field<String> USERNAME = Codecs.STRING.field("username");
        static final Field<String> PASSWORD = Codecs.STRING.field("password");
        static final Field<Integer> MINIMUM_IDLE = Codecs.INT.field("minimumIdle");
        static final Field<Integer> MAXIMUM_POOL_SIZE = Codecs.INT.field("maximumPoolSize");
        static final Field<Duration> CONNECTION_TIMEOUT = POSITIVE_DURATION.field("connectionTimeout");
        static final Field<Duration> VALIDATION_TIMEOUT = POSITIVE_DURATION.field("validationTimeout");
        static final Field<Duration> IDLE_TIMEOUT = POSITIVE_DURATION.field("idleTimeout");
        static final Field<Duration> MAX_LIFETIME = POSITIVE_DURATION.field("maxLifetime");
        static final Field<Duration> SOCKET_TIMEOUT = POSITIVE_DURATION.field("socketTimeout");
        static final Field<Duration> STATEMENT_TIMEOUT = POSITIVE_DURATION.field("statementTimeout");
        static final Field<Integer> DATABASE_PARALLELISM = Codecs.INT.field("databaseParallelism");
        static final Field<Integer> DATABASE_QUEUE_CAPACITY = Codecs.INT.field("databaseQueueCapacity");

        static final Schema SCHEMA = Schema.builder().strict().fields(List.of(
                JDBC_URL, USERNAME, PASSWORD, MINIMUM_IDLE, MAXIMUM_POOL_SIZE, CONNECTION_TIMEOUT,
                VALIDATION_TIMEOUT, IDLE_TIMEOUT, MAX_LIFETIME, SOCKET_TIMEOUT, STATEMENT_TIMEOUT,
                DATABASE_PARALLELISM,
                DATABASE_QUEUE_CAPACITY)).build();

        static final Document EXAMPLE = Document.builder()
                .put(JDBC_URL, "jdbc:postgresql://127.0.0.1:5432/replay")
                .put(USERNAME, "replay")
                .put(PASSWORD, "")
                .put(MINIMUM_IDLE, 1)
                .put(MAXIMUM_POOL_SIZE, 8)
                .put(CONNECTION_TIMEOUT, Duration.ofSeconds(10))
                .put(VALIDATION_TIMEOUT, Duration.ofSeconds(5))
                .put(IDLE_TIMEOUT, Duration.ofMinutes(5))
                .put(MAX_LIFETIME, Duration.ofMinutes(30))
                .put(SOCKET_TIMEOUT, Duration.ofSeconds(30))
                .put(STATEMENT_TIMEOUT, Duration.ofSeconds(20))
                .put(DATABASE_PARALLELISM, 4)
                .put(DATABASE_QUEUE_CAPACITY, 256)
                .build();

        private Postgres() {
        }
    }

    /** {@code storage.local}. */
    static final class Local {
        static final Field<Path> ROOT = RELATIVE_PATH.field("root").withDefault(Path.of("replay-storage"));

        static final Schema SCHEMA = Schema.builder().strict().field(ROOT).build();

        private Local() {
        }
    }

    /** {@code storage.s3}; checked only when selected. */
    static final class S3 {
        static final Field<String> BUCKET = Codecs.STRING.field("bucket").withDefault("");
        static final Field<String> PREFIX = Codecs.STRING.field("prefix").withDefault("");
        static final Field<String> REGION = Codecs.STRING.field("region").withDefault("eu-central-1");
        static final Field<Optional<URI>> ENDPOINT_OVERRIDE =
                OPTIONAL_URI.field("endpointOverride").withDefault(Optional.empty());
        static final Field<Boolean> PATH_STYLE_ACCESS =
                Codecs.BOOLEAN.field("pathStyleAccessEnabled").withDefault(false);
        static final Field<String> CREDENTIAL_PROVIDER =
                Codecs.STRING.field("credentialProvider").withDefault("DEFAULT_CHAIN");
        static final Field<Optional<String>> PROFILE_NAME =
                OPTIONAL_TEXT.field("profileName").withDefault(Optional.empty());
        static final Field<Integer> MAX_ATTEMPTS = Codecs.INT.field("maxAttempts").withDefault(3);
        static final Field<Duration> BASE_BACKOFF =
                POSITIVE_DURATION.field("baseBackoff").withDefault(Duration.ofMillis(100));
        static final Field<Duration> MAX_BACKOFF =
                POSITIVE_DURATION.field("maxBackoff").withDefault(Duration.ofSeconds(2));

        static final Schema SCHEMA = Schema.builder().strict().fields(List.of(
                BUCKET, PREFIX, REGION, ENDPOINT_OVERRIDE, PATH_STYLE_ACCESS, CREDENTIAL_PROVIDER,
                PROFILE_NAME, MAX_ATTEMPTS, BASE_BACKOFF, MAX_BACKOFF)).build();

        private S3() {
        }
    }

    /** {@code storage.sftp}; checked only when selected. Secrets stay in the environment. */
    static final class Sftp {
        static final Field<String> HOST = Codecs.STRING.field("host").withDefault("");
        static final Field<Integer> PORT = Codecs.INT.field("port").withDefault(22);
        static final Field<String> USERNAME = Codecs.STRING.field("username").withDefault("");
        static final Field<String> BASE_PATH = Codecs.STRING.field("basePath").withDefault("");
        static final Field<Optional<Path>> KNOWN_HOSTS_FILE =
                OPTIONAL_RELATIVE_PATH.field("knownHostsFile").withDefault(Optional.empty());
        static final Field<String> AUTHENTICATION = Codecs.STRING.field("authentication").withDefault("SSH_AGENT");
        static final Field<Optional<Path>> PRIVATE_KEY_FILE =
                OPTIONAL_RELATIVE_PATH.field("privateKeyFile").withDefault(Optional.empty());
        static final Field<Optional<String>> PASSWORD_ENV =
                ENVIRONMENT_NAME.field("passwordEnv").withDefault(Optional.empty());
        static final Field<Optional<String>> PASSPHRASE_ENV =
                ENVIRONMENT_NAME.field("privateKeyPassphraseEnv").withDefault(Optional.empty());
        static final Field<Integer> POOL_SIZE = Codecs.INT.field("poolSize").withDefault(4);
        static final Field<Duration> ACQUIRE_TIMEOUT =
                POSITIVE_DURATION.field("acquireTimeout").withDefault(Duration.ofSeconds(5));
        static final Field<Duration> CONNECT_TIMEOUT =
                POSITIVE_DURATION.field("connectTimeout").withDefault(Duration.ofSeconds(10));
        static final Field<Duration> OPERATION_TIMEOUT =
                POSITIVE_DURATION.field("operationTimeout").withDefault(Duration.ofSeconds(30));
        static final Field<Duration> CLOSE_TIMEOUT =
                POSITIVE_DURATION.field("closeTimeout").withDefault(Duration.ofSeconds(10));
        static final Field<Integer> MAX_ATTEMPTS = Codecs.INT.field("maxAttempts").withDefault(3);
        static final Field<Duration> BASE_BACKOFF =
                POSITIVE_DURATION.field("baseBackoff").withDefault(Duration.ofMillis(100));
        static final Field<Duration> MAX_BACKOFF =
                POSITIVE_DURATION.field("maxBackoff").withDefault(Duration.ofSeconds(2));

        static final Schema SCHEMA = Schema.builder().strict().fields(List.of(
                HOST, PORT, USERNAME, BASE_PATH, KNOWN_HOSTS_FILE, AUTHENTICATION, PRIVATE_KEY_FILE,
                PASSWORD_ENV, PASSPHRASE_ENV, POOL_SIZE, ACQUIRE_TIMEOUT, CONNECT_TIMEOUT,
                OPERATION_TIMEOUT, CLOSE_TIMEOUT, MAX_ATTEMPTS, BASE_BACKOFF, MAX_BACKOFF)).build();

        private Sftp() {
        }
    }

    /**
     * {@code storage}. The backend sections are plain values here and are
     * checked against {@link Local}, {@link S3} and {@link Sftp} by the loader.
     */
    static final class Storage {
        static final Field<ReplayRuntimeConfiguration.StorageType> BACKEND =
                Codecs.enumOf(ReplayRuntimeConfiguration.StorageType.class).field("backend");
        static final Field<Node> LOCAL = Codecs.NODE.field("local").withDefault(Local.SCHEMA.defaults());
        static final Field<Node> S3_SECTION = Codecs.NODE.field("s3").withDefault(S3.SCHEMA.defaults());
        static final Field<Node> SFTP_SECTION = Codecs.NODE.field("sftp").withDefault(Sftp.SCHEMA.defaults());

        static final Schema SCHEMA = Schema.builder().strict()
                .fields(List.of(BACKEND, LOCAL, S3_SECTION, SFTP_SECTION)).build();

        static final Document EXAMPLE = Document.builder()
                .put(BACKEND, ReplayRuntimeConfiguration.StorageType.LOCAL)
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
        static final Field<Optional<String>> TOKEN = OPTIONAL_TEXT.field("token").withDefault(Optional.empty());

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
