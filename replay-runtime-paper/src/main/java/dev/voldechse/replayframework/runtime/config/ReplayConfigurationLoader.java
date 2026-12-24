package dev.voldechse.replayframework.runtime.config;

import dev.voldechse.replayframework.api.document.DocumentException;
import dev.voldechse.replayframework.api.document.Field;
import dev.voldechse.replayframework.api.document.codec.Codecs;
import dev.voldechse.replayframework.api.document.io.Documents;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.document.schema.Schema;
import dev.voldechse.replayframework.core.playback.metrics.PlaybackDiagnosticsSettings;
import dev.voldechse.replayframework.runtime.config.ConfigurationSchema.Diagnostics;
import dev.voldechse.replayframework.runtime.config.ConfigurationSchema.Editor;
import dev.voldechse.replayframework.runtime.config.ConfigurationSchema.Inspector;
import dev.voldechse.replayframework.runtime.config.ConfigurationSchema.Playback;
import dev.voldechse.replayframework.runtime.config.ConfigurationSchema.PlaybackDiagnostics;
import dev.voldechse.replayframework.runtime.config.ConfigurationSchema.Postgres;
import dev.voldechse.replayframework.runtime.config.ConfigurationSchema.Recording;
import dev.voldechse.replayframework.runtime.config.ConfigurationSchema.Relay;
import dev.voldechse.replayframework.runtime.config.ConfigurationSchema.Root;
import dev.voldechse.replayframework.runtime.config.ConfigurationSchema.Shutdown;
import dev.voldechse.replayframework.runtime.config.ConfigurationSchema.Storage;
import dev.voldechse.replayframework.runtime.storage.StorageProviders;
import dev.voldechse.replayframework.storage.provider.Secret;
import dev.voldechse.replayframework.storage.provider.StorageProvider;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Loads {@code config.json}.
 *
 * <p>A missing file is created with the values the operator has to decide. An
 * existing file is never rewritten. All problems in it are reported at once,
 * each with its path.
 */
public final class ReplayConfigurationLoader {
    private static final String CONFIG_FILE = "config.json";
    /** Fewest characters of a relay token, as the relay requires. */
    private static final int MIN_TOKEN_LENGTH = 16;

    private final StorageProviders providers;

    /**
     * Creates a loader, which may load many times.
     *
     * @param providers the kinds of stores a configuration may use
     */
    public ReplayConfigurationLoader(StorageProviders providers) {
        this.providers = Objects.requireNonNull(providers, "providers");
    }

    /**
     * Loads {@code config.json} and creates it when it is missing.
     *
     * @param dataDirectory the plugin data directory
     * @return the validated configuration
     * @throws ConfigurationException listing every problem of the file
     */
    public ReplayRuntimeConfiguration load(Path dataDirectory) {
        try {
            return loadChecked(dataDirectory);
        } catch (IllegalArgumentException | DocumentException problem) {
            throw new ConfigurationException(problem.getMessage(), problem);
        } catch (IOException failure) {
            throw new ConfigurationException("config.json cannot be read or created: " + failure.getMessage(), failure);
        }
    }

    private ReplayRuntimeConfiguration loadChecked(Path dataDirectory) throws IOException {
        Path root = normalizeDataDirectory(dataDirectory);
        Path configFile = root.resolve(CONFIG_FILE);
        Files.createDirectories(root);
        if (Files.notExists(configFile, LinkOption.NOFOLLOW_LINKS)) {
            Documents.write(configFile, ConfigurationSchema.template());
        }
        if (!Files.isRegularFile(configFile, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(configFile)) {
            throw new IllegalArgumentException("config.json must be a regular file");
        }
        Document file;
        try {
            file = Documents.read(configFile);
        } catch (DocumentException failure) {
            throw new IllegalArgumentException("config.json is not valid JSON: " + failure.getMessage(), failure);
        }
        Document document = ConfigurationSchema.VERSIONS.migrate(file);
        List<DocumentException> problems = validate(document, root);
        if (!problems.isEmpty()) {
            throw new IllegalArgumentException(describe(problems));
        }
        return read(document, root);
    }

    /**
     * Every problem of the file: its schema, each store against the schema of
     * its provider, and every secret that is not where the file says.
     */
    private List<DocumentException> validate(Document document, Path root) {
        List<DocumentException> problems = new ArrayList<>(Root.SCHEMA.validate(document));
        problems.addAll(missingSecrets(Root.SCHEMA, document, root));
        shortToken(section(document, "relay"), root).ifPresent(problems::add);
        Map<String, Document> stores;
        try {
            stores = Storage.STORES.readFrom(section(document, "storage")).orElse(Map.of());
        } catch (DocumentException alreadyReported) {
            stores = Map.of();
        }
        stores.forEach((name, store) -> {
            for (DocumentException problem : validateStore(store, root)) {
                problems.add(problem.within(name).within(Storage.STORES.name()).within("storage"));
            }
        });
        return problems;
    }

    private List<DocumentException> validateStore(Document store, Path root) {
        try {
            Schema settings = provider(store).settings();
            Document values = store.without(Storage.TYPE);
            List<DocumentException> problems = new ArrayList<>(settings.validate(values));
            problems.addAll(missingSecrets(settings, values, root));
            return problems;
        } catch (DocumentException untyped) {
            return List.of(untyped);
        }
    }

    /** The secrets of a section and the sections in it that cannot be read. */
    private static List<DocumentException> missingSecrets(Schema schema, Document document, Path root) {
        List<DocumentException> problems = new ArrayList<>();
        for (Field<?> field : schema.fields()) {
            secret(field, document).ifPresent(secret -> {
                try {
                    secret.read(root);
                } catch (IllegalArgumentException missing) {
                    problems.add(DocumentException.invalid(missing.getMessage(), missing).within(field.name()));
                }
            });
        }
        schema.sections().forEach((key, inner) -> missingSecrets(inner, section(document, key), root)
                .forEach(problem -> problems.add(problem.within(key))));
        return problems;
    }

    /** The secret of a field. Empty for other fields and for values the schema has already reported. */
    private static Optional<Secret> secret(Field<?> field, Document document) {
        Object value;
        try {
            value = field.readFrom(document).orElse(null);
        } catch (DocumentException alreadyReported) {
            return Optional.empty();
        }
        Object set = value instanceof Optional<?> optional ? optional.orElse(null) : value;
        return set instanceof Secret secret ? Optional.of(secret) : Optional.empty();
    }

    /** The relay refuses a token that could be guessed, so this server does not start with one. */
    private static Optional<DocumentException> shortToken(Document relay, Path root) {
        try {
            return secret(Relay.TOKEN, relay)
                    .filter(token -> token.read(root).length() < MIN_TOKEN_LENGTH)
                    .map(token -> DocumentException.invalid("needs at least " + MIN_TOKEN_LENGTH + " characters")
                            .within(Relay.TOKEN.name()).within("relay"));
        } catch (IllegalArgumentException alreadyReported) {
            return Optional.empty();
        }
    }

    private StorageProvider provider(Document store) {
        return store.require(Storage.TYPE, Codecs.STRING.<StorageProvider>xmap(
                type -> providers.find(type).orElseThrow(() -> new IllegalArgumentException(
                        "expected one of " + providers.types() + ", got \"" + type + "\"")),
                StorageProvider::type));
    }

    private static String describe(List<DocumentException> problems) {
        if (problems.size() == 1) {
            return problems.getFirst().getMessage();
        }
        return problems.stream()
                .map(problem -> "- " + problem.getMessage())
                .collect(Collectors.joining("\n", "config.json has " + problems.size() + " problems:\n", ""));
    }

    private ReplayRuntimeConfiguration read(Document document, Path root) {
        ReplayRuntimeConfiguration.ViewerSettings viewer = build("", () -> new ReplayRuntimeConfiguration.ViewerSettings(
                document.require(Root.VIEWER_URL),
                section(document, "relay").require(Relay.URL),
                section(document, "relay").require(Relay.TOKEN)));
        return build("", () -> new ReplayRuntimeConfiguration(
                readPostgres(section(document, "postgresql")),
                readStorage(section(document, "storage")),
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
                postgres.require(Postgres.STATEMENT_TIMEOUT)));
    }

    private ReplayRuntimeConfiguration.StorageSettings readStorage(Document storage) {
        Map<String, ReplayRuntimeConfiguration.StoreSettings> stores = new LinkedHashMap<>();
        storage.require(Storage.STORES).forEach((name, store) -> stores.put(name,
                new ReplayRuntimeConfiguration.StoreSettings(provider(store), store.without(Storage.TYPE))));
        return build("storage", () -> new ReplayRuntimeConfiguration.StorageSettings(
                storage.require(Storage.ACTIVE), stores));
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
