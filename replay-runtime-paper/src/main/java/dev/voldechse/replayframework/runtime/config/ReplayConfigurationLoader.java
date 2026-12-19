package dev.voldechse.replayframework.runtime.config;

import dev.voldechse.replayframework.api.document.DocumentException;
import dev.voldechse.replayframework.api.document.io.Documents;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.document.node.Node;
import dev.voldechse.replayframework.api.document.schema.Schema;
import dev.voldechse.replayframework.core.playback.metrics.PlaybackDiagnosticsSettings;
import dev.voldechse.replayframework.runtime.config.ConfigurationSchema.Diagnostics;
import dev.voldechse.replayframework.runtime.config.ConfigurationSchema.Editor;
import dev.voldechse.replayframework.runtime.config.ConfigurationSchema.Inspector;
import dev.voldechse.replayframework.runtime.config.ConfigurationSchema.Local;
import dev.voldechse.replayframework.runtime.config.ConfigurationSchema.Playback;
import dev.voldechse.replayframework.runtime.config.ConfigurationSchema.PlaybackDiagnostics;
import dev.voldechse.replayframework.runtime.config.ConfigurationSchema.Postgres;
import dev.voldechse.replayframework.runtime.config.ConfigurationSchema.Recording;
import dev.voldechse.replayframework.runtime.config.ConfigurationSchema.Relay;
import dev.voldechse.replayframework.runtime.config.ConfigurationSchema.Root;
import dev.voldechse.replayframework.runtime.config.ConfigurationSchema.S3;
import dev.voldechse.replayframework.runtime.config.ConfigurationSchema.Sftp;
import dev.voldechse.replayframework.runtime.config.ConfigurationSchema.Shutdown;
import dev.voldechse.replayframework.runtime.config.ConfigurationSchema.Storage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import static dev.voldechse.replayframework.runtime.config.ReplayRuntimeConfiguration.StorageType;

/**
 * Loads and validates {@code config.json}, the one configuration file of the
 * Paper runtime.
 *
 * <p>A missing file is created with every option and safe local defaults.
 * An existing file is only read, never rewritten. Every problem in it is
 * reported at once, each with its path, so a file can be fixed in one go.</p>
 */
public final class ReplayConfigurationLoader {
    private static final String CONFIG_FILE = "config.json";

    /** Creates a loader; it holds no state, so one may load many times. */
    public ReplayConfigurationLoader() {
    }

    /**
     * Loads {@code config.json}, creating it with defaults when absent.
     *
     * @param dataDirectory the plugin data directory
     * @return the validated configuration
     * @throws IllegalArgumentException listing every problem of the file
     */
    public ReplayRuntimeConfiguration load(Path dataDirectory) {
        Path root = normalizeDataDirectory(dataDirectory);
        Path configFile = root.resolve(CONFIG_FILE);
        Document document;
        try {
            Files.createDirectories(root);
            if (Files.notExists(configFile, LinkOption.NOFOLLOW_LINKS)) {
                Documents.write(configFile, ConfigurationSchema.template());
            }
            if (!Files.isRegularFile(configFile, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(configFile)) {
                throw new IllegalArgumentException("config.json must be a regular file");
            }
            document = Documents.read(configFile);
        } catch (IOException failure) {
            throw new IllegalArgumentException("could not load " + configFile, failure);
        } catch (DocumentException failure) {
            throw new IllegalArgumentException("config.json is not valid JSON: " + failure.getMessage(), failure);
        }
        try {
            document = ConfigurationSchema.VERSIONS.migrate(document);
        } catch (DocumentException failure) {
            throw new IllegalArgumentException(failure.getMessage(), failure);
        }
        List<DocumentException> problems = validate(document);
        if (!problems.isEmpty()) {
            throw new IllegalArgumentException(describe(problems));
        }
        try {
            return read(document, root);
        } catch (DocumentException failure) {
            throw new IllegalArgumentException(failure.getMessage(), failure);
        }
    }

    /** Every problem of the file: the schema, and the sections of the selected storage backend. */
    private static List<DocumentException> validate(Document document) {
        List<DocumentException> problems = new ArrayList<>(Root.SCHEMA.validate(document));
        Document storage = section(document, "storage");
        validateNested(storage, Storage.LOCAL.name(), Local.SCHEMA, problems);
        Optional<StorageType> backend;
        try {
            backend = Storage.BACKEND.readFrom(storage);
        } catch (DocumentException alreadyReported) {
            backend = Optional.empty();
        }
        if (backend.equals(Optional.of(StorageType.S3))) {
            validateNested(storage, Storage.S3_SECTION.name(), S3.SCHEMA, problems);
        } else if (backend.equals(Optional.of(StorageType.SFTP))) {
            validateNested(storage, Storage.SFTP_SECTION.name(), Sftp.SCHEMA, problems);
        }
        return problems;
    }

    private static void validateNested(Document storage, String key, Schema schema, List<DocumentException> problems) {
        Node node = storage.node(key).filter(found -> !found.isNull()).orElse(Document.empty());
        if (!(node instanceof Document section)) {
            problems.add(DocumentException.wrongType("object", node).within(key).within("storage"));
            return;
        }
        for (DocumentException problem : schema.validate(section)) {
            problems.add(problem.within(key).within("storage"));
        }
    }

    private static String describe(List<DocumentException> problems) {
        if (problems.size() == 1) {
            return problems.getFirst().getMessage();
        }
        return problems.stream()
                .map(problem -> "- " + problem.getMessage())
                .collect(Collectors.joining("\n", "config.json has " + problems.size() + " problems:\n", ""));
    }

    private static ReplayRuntimeConfiguration read(Document document, Path root) {
        ReplayRuntimeConfiguration.ViewerSettings viewer = build("", () -> new ReplayRuntimeConfiguration.ViewerSettings(
                document.require(Root.VIEWER_URL),
                section(document, "relay").require(Relay.URL),
                section(document, "relay").require(Relay.TOKEN)));
        return build("", () -> new ReplayRuntimeConfiguration(
                readPostgres(section(document, "postgresql")),
                readStorage(section(document, "storage"), root),
                readRecording(section(document, "recording"), root),
                readPlayback(section(document, "playback"), root),
                new ReplayRuntimeConfiguration.ShutdownSettings(section(document, "shutdown").require(Shutdown.TIMEOUT)),
                readDiagnostics(section(document, "diagnostics")),
                viewer,
                readEditor(section(document, "editor"))));
    }

    private static ReplayRuntimeConfiguration.PostgresSettings readPostgres(Document postgres) {
        return build("postgresql", () -> new ReplayRuntimeConfiguration.PostgresSettings(
                postgres.require(Postgres.JDBC_URL),
                postgres.require(Postgres.USERNAME),
                postgres.require(Postgres.PASSWORD),
                postgres.require(Postgres.MINIMUM_IDLE),
                postgres.require(Postgres.MAXIMUM_POOL_SIZE),
                postgres.require(Postgres.CONNECTION_TIMEOUT),
                postgres.require(Postgres.VALIDATION_TIMEOUT),
                postgres.require(Postgres.IDLE_TIMEOUT),
                postgres.require(Postgres.MAX_LIFETIME),
                postgres.require(Postgres.SOCKET_TIMEOUT),
                postgres.require(Postgres.STATEMENT_TIMEOUT),
                postgres.require(Postgres.DATABASE_PARALLELISM),
                postgres.require(Postgres.DATABASE_QUEUE_CAPACITY)));
    }

    private static ReplayRuntimeConfiguration.StorageSettings readStorage(Document storage, Path root) {
        StorageType backend = storage.require(Storage.BACKEND);
        Path localRoot = root.resolve(section(storage, Storage.LOCAL.name()).require(Local.ROOT)).normalize();
        if (backend == StorageType.LOCAL && Files.isSymbolicLink(localRoot)) {
            throw new IllegalArgumentException("storage.local.root must not be a symbolic link");
        }
        Optional<ReplayRuntimeConfiguration.S3Settings> s3 = backend == StorageType.S3
                ? Optional.of(readS3(section(storage, Storage.S3_SECTION.name())))
                : Optional.empty();
        Optional<ReplayRuntimeConfiguration.SftpSettings> sftp = backend == StorageType.SFTP
                ? Optional.of(readSftp(section(storage, Storage.SFTP_SECTION.name()), root))
                : Optional.empty();
        return new ReplayRuntimeConfiguration.StorageSettings(backend, localRoot, s3, sftp);
    }

    private static ReplayRuntimeConfiguration.S3Settings readS3(Document s3) {
        return build("storage.s3", () -> new ReplayRuntimeConfiguration.S3Settings(
                s3.require(S3.BUCKET),
                s3.require(S3.PREFIX),
                s3.require(S3.REGION),
                s3.require(S3.ENDPOINT_OVERRIDE),
                s3.require(S3.PATH_STYLE_ACCESS),
                s3.require(S3.CREDENTIAL_PROVIDER),
                s3.require(S3.PROFILE_NAME),
                s3.require(S3.MAX_ATTEMPTS),
                s3.require(S3.BASE_BACKOFF),
                s3.require(S3.MAX_BACKOFF)));
    }

    private static ReplayRuntimeConfiguration.SftpSettings readSftp(Document sftp, Path root) {
        return build("storage.sftp", () -> new ReplayRuntimeConfiguration.SftpSettings(
                sftp.require(Sftp.HOST),
                sftp.require(Sftp.PORT),
                sftp.require(Sftp.USERNAME),
                sftp.require(Sftp.BASE_PATH),
                sftp.require(Sftp.KNOWN_HOSTS_FILE).map(path -> root.resolve(path).normalize()),
                sftp.require(Sftp.AUTHENTICATION),
                sftp.require(Sftp.PRIVATE_KEY_FILE).map(path -> root.resolve(path).normalize()),
                sftp.require(Sftp.PASSWORD_ENV),
                sftp.require(Sftp.PASSPHRASE_ENV),
                sftp.require(Sftp.POOL_SIZE),
                sftp.require(Sftp.ACQUIRE_TIMEOUT),
                sftp.require(Sftp.CONNECT_TIMEOUT),
                sftp.require(Sftp.OPERATION_TIMEOUT),
                sftp.require(Sftp.CLOSE_TIMEOUT),
                sftp.require(Sftp.MAX_ATTEMPTS),
                sftp.require(Sftp.BASE_BACKOFF),
                sftp.require(Sftp.MAX_BACKOFF)));
    }

    private static ReplayRuntimeConfiguration.RecordingSettings readRecording(Document recording, Path root) {
        return build("recording", () -> new ReplayRuntimeConfiguration.RecordingSettings(
                root.resolve(recording.require(Recording.WORKSPACE_ROOT)).normalize(),
                recording.require(Recording.MAX_SEGMENT_BYTES),
                recording.require(Recording.MAX_SEGMENT_DURATION),
                recording.require(Recording.CHECKPOINT_INTERVAL),
                recording.require(Recording.CHECKPOINT_TICK_BUDGET),
                recording.require(Recording.MAX_QUEUE_BYTES),
                recording.require(Recording.KEEP_FAILED_WORK),
                recording.require(Recording.PUBLISH_RETRY_WINDOW)));
    }

    private static ReplayRuntimeConfiguration.PlaybackSettings readPlayback(Document playback, Path root) {
        Path work = root.resolve(playback.require(Playback.WORK_DIRECTORY)).normalize();
        Path cache = root.resolve(playback.require(Playback.CACHE_ROOT)).normalize();
        if (Files.isSymbolicLink(work) || Files.isSymbolicLink(cache)) {
            throw new IllegalArgumentException("playback work and cache roots must not be symbolic links");
        }
        Document diagnostics = section(playback, "diagnostics");
        return build("playback", () -> new ReplayRuntimeConfiguration.PlaybackSettings(
                work,
                cache,
                playback.require(Playback.CACHE_MAX_BYTES),
                playback.require(Playback.PRELOAD_AHEAD),
                playback.require(Playback.RETAIN_BEHIND),
                playback.require(Playback.MINIMUM_RESUME_BUFFER),
                playback.require(Playback.MAXIMUM_OUTBOUND_DELAY),
                playback.require(Playback.MEMORY_BUDGET_BYTES),
                playback.require(Playback.DISK_BUDGET_BYTES),
                playback.require(Playback.MAX_PARALLEL_FETCHES),
                new PlaybackDiagnosticsSettings(
                        diagnostics.require(PlaybackDiagnostics.STALL_THRESHOLD),
                        diagnostics.require(PlaybackDiagnostics.SLOW_LOAD_THRESHOLD),
                        diagnostics.require(PlaybackDiagnostics.RELOAD_WINDOW),
                        diagnostics.require(PlaybackDiagnostics.LOG_ALERTS),
                        diagnostics.require(PlaybackDiagnostics.LOG_ON_CLOSE))));
    }

    private static ReplayRuntimeConfiguration.DiagnosticsSettings readDiagnostics(Document diagnostics) {
        Document inspector = section(diagnostics, "inspector");
        return build("", () -> new ReplayRuntimeConfiguration.DiagnosticsSettings(
                diagnostics.require(Diagnostics.PUBLISHER),
                diagnostics.require(Diagnostics.BYTEBIN_URL),
                new ReplayRuntimeConfiguration.InspectorSettings(
                        inspector.require(Inspector.ENABLED),
                        inspector.require(Inspector.IDLE_TIMEOUT))));
    }

    private static ReplayRuntimeConfiguration.EditorSettings readEditor(Document editor) {
        return build("", () -> new ReplayRuntimeConfiguration.EditorSettings(
                editor.require(Editor.ENABLED),
                editor.require(Editor.IDLE_TIMEOUT)));
    }

    /**
     * Runs a settings constructor, whose own checks span several values,
     * and places its failure in the section.
     */
    private static <T> T build(String path, Supplier<T> constructor) {
        try {
            return constructor.get();
        } catch (DocumentException failure) {
            throw failure;
        } catch (IllegalArgumentException failure) {
            throw new IllegalArgumentException(
                    path.isEmpty() ? failure.getMessage() : path + ": " + failure.getMessage(), failure);
        }
    }

    /** @return the section under the key, or an empty one, which reads as all defaults */
    private static Document section(Document parent, String key) {
        return parent.node(key).filter(Document.class::isInstance).map(Document.class::cast).orElse(Document.empty());
    }

    private static Path normalizeDataDirectory(Path dataDirectory) {
        Path root = Objects.requireNonNull(dataDirectory, "dataDirectory").toAbsolutePath().normalize();
        if (Files.exists(root, LinkOption.NOFOLLOW_LINKS) && Files.isSymbolicLink(root)) {
            throw new IllegalArgumentException("dataDirectory must not be a symbolic link");
        }
        return root;
    }
}
