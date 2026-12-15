package dev.voldechse.replayframework.runtime.config;

import dev.voldechse.replayframework.core.playback.metrics.PlaybackDiagnosticsSettings;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Objects;
import java.util.Set;
import java.util.Locale;
import java.util.Optional;

/** Immutable, validated configuration consumed by the Paper runtime modules. */
public final class ReplayRuntimeConfiguration {
    private final PostgresSettings postgresql;
    private final StorageSettings storage;
    private final RecordingSettings recording;
    private final PlaybackSettings playback;
    private final ShutdownSettings shutdown;
    private final DiagnosticsSettings diagnostics;
    private final ViewerSettings viewer;
    private final EditorSettings editor;

    /**
     * Compatibility constructor for callers created before shutdown timeout
     * became part of the runtime configuration.
     */
    public ReplayRuntimeConfiguration(
            PostgresSettings postgresql,
            StorageSettings storage,
            RecordingSettings recording,
            PlaybackSettings playback) {
        this(postgresql, storage, recording, playback,
                new ShutdownSettings(Duration.ofSeconds(30)));
    }

    public ReplayRuntimeConfiguration(
            PostgresSettings postgresql,
            StorageSettings storage,
            RecordingSettings recording,
            PlaybackSettings playback,
            ShutdownSettings shutdown) {
        this(postgresql, storage, recording, playback, shutdown, DiagnosticsSettings.FILES);
    }

    public ReplayRuntimeConfiguration(
            PostgresSettings postgresql,
            StorageSettings storage,
            RecordingSettings recording,
            PlaybackSettings playback,
            ShutdownSettings shutdown,
            DiagnosticsSettings diagnostics) {
        this(postgresql, storage, recording, playback, shutdown, diagnostics, ViewerSettings.NONE);
    }

    public ReplayRuntimeConfiguration(
            PostgresSettings postgresql,
            StorageSettings storage,
            RecordingSettings recording,
            PlaybackSettings playback,
            ShutdownSettings shutdown,
            DiagnosticsSettings diagnostics,
            ViewerSettings viewer) {
        this(postgresql, storage, recording, playback, shutdown, diagnostics, viewer, EditorSettings.OFF);
    }

    public ReplayRuntimeConfiguration(
            PostgresSettings postgresql,
            StorageSettings storage,
            RecordingSettings recording,
            PlaybackSettings playback,
            ShutdownSettings shutdown,
            DiagnosticsSettings diagnostics,
            ViewerSettings viewer,
            EditorSettings editor) {
        this.editor = Objects.requireNonNull(editor, "editor");
        this.viewer = Objects.requireNonNull(viewer, "viewer");
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
        this.postgresql = Objects.requireNonNull(postgresql, "postgresql");
        this.storage = Objects.requireNonNull(storage, "storage");
        this.recording = Objects.requireNonNull(recording, "recording");
        this.playback = Objects.requireNonNull(playback, "playback");
        this.shutdown = Objects.requireNonNull(shutdown, "shutdown");
        if (diagnostics.publisher() == ReportPublisherType.BYTEBIN && viewer.url().isEmpty()) {
            throw new IllegalArgumentException("diagnostics.publisher BYTEBIN needs viewerUrl");
        }
    }

    public PostgresSettings postgresql() {
        return postgresql;
    }

    public StorageSettings storage() {
        return storage;
    }

    public RecordingSettings recording() {
        return recording;
    }

    public PlaybackSettings playback() {
        return playback;
    }

    public ShutdownSettings shutdown() {
        return shutdown;
    }

    public DiagnosticsSettings diagnostics() {
        return diagnostics;
    }

    public ViewerSettings viewer() {
        return viewer;
    }

    public EditorSettings editor() {
        return editor;
    }

    /**
     * Editing metadata from a browser.
     *
     * @param enabled whether editors may be opened
     * @param idleTimeout how long connected browsers may ask for nothing
     */
    public record EditorSettings(boolean enabled, Duration idleTimeout) {

        /** Switched off. */
        public static final EditorSettings OFF = new EditorSettings(false, Duration.ofMinutes(30));

        public EditorSettings {
            Objects.requireNonNull(idleTimeout, "idleTimeout");
            if (idleTimeout.isZero() || idleTimeout.isNegative()) {
                throw new IllegalArgumentException("editor.idleTimeout must be positive");
            }
        }
    }

    @Override
    public String toString() {
        return "ReplayRuntimeConfiguration["
                + "postgresql=" + postgresql
                + ", storage=" + storage
                + ", recording=" + recording
                + ", playback=" + playback
                + ", shutdown=" + shutdown
                + ']';
    }

    /** Where published diagnostics reports go. */
    public enum ReportPublisherType {
        /** A report file in the plugin directory; nothing leaves the server. */
        FILE,
        /** A bytebin store, opened by a link to the viewer. */
        BYTEBIN
    }

    /**
     * Publishing of diagnostics reports.
     *
     * @param publisher where reports go
     * @param bytebinUrl address of the bytebin store as this server reaches it
     * @param inspector who may look at packet contents
     */
    public record DiagnosticsSettings(
            ReportPublisherType publisher,
            Optional<URI> bytebinUrl,
            InspectorSettings inspector) {

        /** Report files only. */
        public static final DiagnosticsSettings FILES =
                new DiagnosticsSettings(ReportPublisherType.FILE, Optional.empty(), InspectorSettings.OFF);

        public DiagnosticsSettings {
            Objects.requireNonNull(publisher, "publisher");
            Objects.requireNonNull(bytebinUrl, "bytebinUrl");
            Objects.requireNonNull(inspector, "inspector");
            bytebinUrl.ifPresent(url -> requireWebAddress(url, "diagnostics.bytebinUrl"));
            if (publisher == ReportPublisherType.BYTEBIN && bytebinUrl.isEmpty()) {
                throw new IllegalArgumentException("diagnostics.publisher BYTEBIN needs diagnostics.bytebinUrl");
            }
        }
    }

    /**
     * The packet inspector.
     *
     * @param enabled whether packet contents may be inspected
     * @param idleTimeout how long connected browsers may ask for nothing
     */
    public record InspectorSettings(boolean enabled, Duration idleTimeout) {

        /** Switched off. */
        public static final InspectorSettings OFF = new InspectorSettings(false, Duration.ofMinutes(30));

        public InspectorSettings {
            Objects.requireNonNull(idleTimeout, "idleTimeout");
            if (idleTimeout.isZero() || idleTimeout.isNegative()) {
                throw new IllegalArgumentException("diagnostics.inspector.idleTimeout must be positive");
            }
        }
    }

    /**
     * The viewer and its relay, which links and browser sessions need.
     *
     * @param url address of the viewer, as browsers reach it
     * @param relayUrl address of the relay as this server reaches it; empty
     *                 means the address of the viewer
     * @param relayToken token of the relay; without it no browser session
     *                   can be opened
     */
    public record ViewerSettings(Optional<URI> url, Optional<URI> relayUrl, Optional<String> relayToken) {

        /** Fewest characters of a relay token, as the relay requires. */
        public static final int MIN_TOKEN_LENGTH = 16;

        /** No viewer. */
        public static final ViewerSettings NONE =
                new ViewerSettings(Optional.empty(), Optional.empty(), Optional.empty());

        public ViewerSettings {
            Objects.requireNonNull(url, "url");
            Objects.requireNonNull(relayUrl, "relayUrl");
            Objects.requireNonNull(relayToken, "relayToken");
            url.ifPresent(address -> requireWebAddress(address, "viewerUrl"));
            relayUrl.ifPresent(address -> {
                String scheme = String.valueOf(address.getScheme()).toLowerCase(Locale.ROOT);
                if (!Set.of("http", "https", "ws", "wss").contains(scheme) || address.getHost() == null
                        || address.getUserInfo() != null || address.getQuery() != null
                        || address.getFragment() != null) {
                    throw new IllegalArgumentException("relay.url must be an http, https, ws or wss address "
                            + "without credentials, query or fragment");
                }
            });
            if (relayToken.isPresent() && relayToken.get().length() < MIN_TOKEN_LENGTH) {
                throw new IllegalArgumentException(
                        "relay.token needs at least " + MIN_TOKEN_LENGTH + " characters");
            }
            if (relayUrl.isPresent() && relayToken.isEmpty()) {
                throw new IllegalArgumentException("relay.url needs relay.token");
            }
            if (relayToken.isPresent() && url.isEmpty()) {
                throw new IllegalArgumentException("relay.token needs viewerUrl");
            }
        }

        /** Leaves the token out. */
        @Override
        public String toString() {
            return "ViewerSettings[url=" + url + ", relayUrl=" + relayUrl
                    + ", relayToken=" + (relayToken.isPresent() ? "<set>" : "<unset>") + ']';
        }
    }

    private static void requireWebAddress(URI url, String path) {
        boolean web = "https".equalsIgnoreCase(url.getScheme()) || "http".equalsIgnoreCase(url.getScheme());
        if (!web || url.getHost() == null || url.getUserInfo() != null
                || url.getQuery() != null || url.getFragment() != null) {
            throw new IllegalArgumentException(
                    path + " must be an http or https address without credentials, query or fragment");
        }
    }

    public enum StorageType {
        LOCAL,
        S3,
        SFTP
    }

    /** PostgreSQL connection values, including the configured password. */
    public static final class PostgresSettings {
        private final String jdbcUrl;
        private final String username;
        private final String password;
        private final int minimumIdle;
        private final int maximumPoolSize;
        private final Duration connectionTimeout;
        private final Duration validationTimeout;
        private final Duration idleTimeout;
        private final Duration maxLifetime;
        private final Duration socketTimeout;
        private final Duration statementTimeout;
        private final int databaseParallelism;
        private final int databaseQueueCapacity;

        public PostgresSettings(
                String jdbcUrl,
                String username,
                String password,
                int minimumIdle,
                int maximumPoolSize,
                Duration connectionTimeout,
                Duration validationTimeout,
                Duration idleTimeout,
                Duration maxLifetime,
                Duration socketTimeout,
                Duration statementTimeout,
                int databaseParallelism,
                int databaseQueueCapacity) {
            this.jdbcUrl = requireNonBlank(jdbcUrl, "jdbcUrl");
            if (!this.jdbcUrl.startsWith("jdbc:postgresql:")) {
                throw new IllegalArgumentException("jdbcUrl must use the PostgreSQL JDBC scheme");
            }
            this.username = requireNonBlank(username, "username");
            this.password = requireNonBlank(password, "password");
            if (minimumIdle < 0) {
                throw new IllegalArgumentException("minimumIdle must not be negative");
            }
            if (maximumPoolSize <= 0 || minimumIdle > maximumPoolSize) {
                throw new IllegalArgumentException(
                        "maximumPoolSize must be positive and minimumIdle must not exceed it");
            }
            this.minimumIdle = minimumIdle;
            this.maximumPoolSize = maximumPoolSize;
            this.connectionTimeout = requirePositive(connectionTimeout, "connectionTimeout");
            this.validationTimeout = requirePositive(validationTimeout, "validationTimeout");
            this.idleTimeout = requirePositive(idleTimeout, "idleTimeout");
            this.maxLifetime = requirePositive(maxLifetime, "maxLifetime");
            this.socketTimeout = requirePositive(socketTimeout, "socketTimeout");
            this.statementTimeout = requirePositive(statementTimeout, "statementTimeout");
            if (databaseParallelism <= 0) {
                throw new IllegalArgumentException("databaseParallelism must be positive");
            }
            if (databaseQueueCapacity <= 0) {
                throw new IllegalArgumentException("databaseQueueCapacity must be positive");
            }
            this.databaseParallelism = databaseParallelism;
            this.databaseQueueCapacity = databaseQueueCapacity;
        }

        public String jdbcUrl() {
            return jdbcUrl;
        }

        public String username() {
            return username;
        }

        public String password() {
            return password;
        }

        public int minimumIdle() {
            return minimumIdle;
        }

        public int maximumPoolSize() {
            return maximumPoolSize;
        }

        public Duration connectionTimeout() {
            return connectionTimeout;
        }

        public Duration validationTimeout() {
            return validationTimeout;
        }

        public Duration idleTimeout() {
            return idleTimeout;
        }

        public Duration socketTimeout() {
            return socketTimeout;
        }

        public Duration statementTimeout() {
            return statementTimeout;
        }

        public Duration maxLifetime() {
            return maxLifetime;
        }

        public int databaseParallelism() {
            return databaseParallelism;
        }

        public int databaseQueueCapacity() {
            return databaseQueueCapacity;
        }

        @Override
        public String toString() {
            return "PostgresSettings["
                    + "jdbcUrl=" + jdbcUrl
                    + ", username=<configured>"
                    + ", password=<redacted>"
                    + ", pool=" + maximumPoolSize
                    + ", databaseParallelism=" + databaseParallelism
                    + ']';
        }
    }

    /** Storage selection and the backend values needed by the selected module. */
    public static final class StorageSettings {
        private final StorageType backend;
        private final Path localRoot;
        private final Optional<S3Settings> s3;
        private final Optional<SftpSettings> sftp;

        public StorageSettings(
                StorageType backend,
                Path localRoot,
                Optional<S3Settings> s3,
                Optional<SftpSettings> sftp) {
            this.backend = Objects.requireNonNull(backend, "backend");
            this.localRoot = Objects.requireNonNull(localRoot, "localRoot")
                    .toAbsolutePath().normalize();
            this.s3 = Objects.requireNonNull(s3, "s3");
            this.sftp = Objects.requireNonNull(sftp, "sftp");
        }

        public StorageType backend() {
            return backend;
        }

        public Path localRoot() {
            return localRoot;
        }

        public Optional<S3Settings> s3() {
            return s3;
        }

        public Optional<SftpSettings> sftp() {
            return sftp;
        }

        @Override
        public String toString() {
            return "StorageSettings[backend=" + backend + ", localRoot=<configured>]";
        }
    }

    /** Raw S3 values; the S3 module performs its established backend validation. */
    public static final class S3Settings {
        private final String bucket;
        private final String prefix;
        private final String region;
        private final Optional<URI> endpointOverride;
        private final boolean pathStyleAccessEnabled;
        private final String credentialProvider;
        private final Optional<String> profileName;
        private final int maxAttempts;
        private final Duration baseBackoff;
        private final Duration maxBackoff;

        public S3Settings(
                String bucket,
                String prefix,
                String region,
                Optional<URI> endpointOverride,
                boolean pathStyleAccessEnabled,
                String credentialProvider,
                Optional<String> profileName,
                int maxAttempts,
                Duration baseBackoff,
                Duration maxBackoff) {
            this.bucket = Objects.requireNonNull(bucket, "bucket");
            this.prefix = Objects.requireNonNull(prefix, "prefix");
            this.region = requireNonBlank(region, "region");
            this.endpointOverride = Objects.requireNonNull(endpointOverride, "endpointOverride");
            this.pathStyleAccessEnabled = pathStyleAccessEnabled;
            this.credentialProvider = requireNonBlank(credentialProvider, "credentialProvider");
            this.profileName = Objects.requireNonNull(profileName, "profileName");
            this.maxAttempts = maxAttempts;
            this.baseBackoff = Objects.requireNonNull(baseBackoff, "baseBackoff");
            this.maxBackoff = Objects.requireNonNull(maxBackoff, "maxBackoff");
        }

        public String bucket() { return bucket; }
        public String prefix() { return prefix; }
        public String region() { return region; }
        public Optional<URI> endpointOverride() { return endpointOverride; }
        public boolean pathStyleAccessEnabled() { return pathStyleAccessEnabled; }
        public String credentialProvider() { return credentialProvider; }
        public Optional<String> profileName() { return profileName; }
        public int maxAttempts() { return maxAttempts; }
        public Duration baseBackoff() { return baseBackoff; }
        public Duration maxBackoff() { return maxBackoff; }

        @Override
        public String toString() {
            return "S3Settings[bucket=<configured>, region=" + region
                    + ", credentialProvider=" + credentialProvider + ']';
        }
    }

    /** Raw SFTP values; authentication secrets are kept as environment references. */
    public static final class SftpSettings {
        private final String host;
        private final int port;
        private final String username;
        private final String basePath;
        private final Optional<Path> knownHostsFile;
        private final String authentication;
        private final Optional<Path> privateKeyFile;
        private final Optional<String> passwordEnv;
        private final Optional<String> privateKeyPassphraseEnv;
        private final int poolSize;
        private final Duration acquireTimeout;
        private final Duration connectTimeout;
        private final Duration operationTimeout;
        private final Duration closeTimeout;
        private final int maxAttempts;
        private final Duration baseBackoff;
        private final Duration maxBackoff;

        public SftpSettings(
                String host,
                int port,
                String username,
                String basePath,
                Optional<Path> knownHostsFile,
                String authentication,
                Optional<Path> privateKeyFile,
                Optional<String> passwordEnv,
                Optional<String> privateKeyPassphraseEnv,
                int poolSize,
                Duration acquireTimeout,
                Duration connectTimeout,
                Duration operationTimeout,
                Duration closeTimeout,
                int maxAttempts,
                Duration baseBackoff,
                Duration maxBackoff) {
            this.host = Objects.requireNonNull(host, "host");
            this.port = port;
            this.username = Objects.requireNonNull(username, "username");
            this.basePath = Objects.requireNonNull(basePath, "basePath");
            this.knownHostsFile = Objects.requireNonNull(knownHostsFile, "knownHostsFile");
            this.authentication = requireNonBlank(authentication, "authentication");
            this.privateKeyFile = Objects.requireNonNull(privateKeyFile, "privateKeyFile");
            this.passwordEnv = Objects.requireNonNull(passwordEnv, "passwordEnv");
            this.privateKeyPassphraseEnv = Objects.requireNonNull(
                    privateKeyPassphraseEnv, "privateKeyPassphraseEnv");
            this.poolSize = poolSize;
            this.acquireTimeout = Objects.requireNonNull(acquireTimeout, "acquireTimeout");
            this.connectTimeout = Objects.requireNonNull(connectTimeout, "connectTimeout");
            this.operationTimeout = Objects.requireNonNull(operationTimeout, "operationTimeout");
            this.closeTimeout = Objects.requireNonNull(closeTimeout, "closeTimeout");
            this.maxAttempts = maxAttempts;
            this.baseBackoff = Objects.requireNonNull(baseBackoff, "baseBackoff");
            this.maxBackoff = Objects.requireNonNull(maxBackoff, "maxBackoff");
        }

        public String host() { return host; }
        public int port() { return port; }
        public String username() { return username; }
        public String basePath() { return basePath; }
        public Optional<Path> knownHostsFile() { return knownHostsFile; }
        public String authentication() { return authentication; }
        public Optional<Path> privateKeyFile() { return privateKeyFile; }
        public Optional<String> passwordEnv() { return passwordEnv; }
        public Optional<String> privateKeyPassphraseEnv() { return privateKeyPassphraseEnv; }
        public int poolSize() { return poolSize; }
        public Duration acquireTimeout() { return acquireTimeout; }
        public Duration connectTimeout() { return connectTimeout; }
        public Duration operationTimeout() { return operationTimeout; }
        public Duration closeTimeout() { return closeTimeout; }
        public int maxAttempts() { return maxAttempts; }
        public Duration baseBackoff() { return baseBackoff; }
        public Duration maxBackoff() { return maxBackoff; }

        @Override
        public String toString() {
            return "SftpSettings[host=<configured>, username=<configured>, authentication="
                    + authentication + ']';
        }
    }

    public static final class RecordingSettings {
        private final Path workspaceRoot;
        private final long maxSegmentBytes;
        private final Duration maxSegmentDuration;
        private final Duration checkpointInterval;
        private final long maxQueueBytes;
        private final Duration keepFailedWork;
        private final Duration publishRetryWindow;

        public RecordingSettings(
                Path workspaceRoot,
                long maxSegmentBytes,
                Duration maxSegmentDuration,
                Duration checkpointInterval,
                long maxQueueBytes,
                Duration keepFailedWork,
                Duration publishRetryWindow) {
            this.workspaceRoot = absolute(workspaceRoot, "workspaceRoot");
            this.maxSegmentBytes = positive(maxSegmentBytes, "maxSegmentBytes");
            this.maxSegmentDuration = requirePositive(maxSegmentDuration, "maxSegmentDuration");
            this.checkpointInterval = requirePositive(checkpointInterval, "checkpointInterval");
            this.maxQueueBytes = positive(maxQueueBytes, "maxQueueBytes");
            this.keepFailedWork = requirePositive(keepFailedWork, "keepFailedWork");
            this.publishRetryWindow = requirePositive(publishRetryWindow, "publishRetryWindow");
        }

        public Path workspaceRoot() { return workspaceRoot; }
        public long maxSegmentBytes() { return maxSegmentBytes; }
        public Duration maxSegmentDuration() { return maxSegmentDuration; }
        public Duration checkpointInterval() { return checkpointInterval; }
        public long maxQueueBytes() { return maxQueueBytes; }
        public Duration keepFailedWork() { return keepFailedWork; }
        public Duration publishRetryWindow() { return publishRetryWindow; }

        @Override
        public String toString() {
            return "RecordingSettings[workspaceRoot=<configured>, maxSegmentBytes="
                    + maxSegmentBytes + ']';
        }
    }

    public static final class PlaybackSettings {
        private final Path workDirectory;
        private final Path cacheRoot;
        private final long cacheMaxBytes;
        private final Duration preloadAhead;
        private final Duration retainBehind;
        private final Duration minimumResumeBuffer;
        private final long memoryBudgetBytes;
        private final long diskBudgetBytes;
        private final int maxParallelFetches;
        private final PlaybackDiagnosticsSettings diagnostics;

        public PlaybackSettings(
                Path workDirectory,
                Path cacheRoot,
                long cacheMaxBytes,
                Duration preloadAhead,
                Duration retainBehind,
                Duration minimumResumeBuffer,
                long memoryBudgetBytes,
                long diskBudgetBytes,
                int maxParallelFetches) {
            this(workDirectory, cacheRoot, cacheMaxBytes, preloadAhead, retainBehind, minimumResumeBuffer,
                    memoryBudgetBytes, diskBudgetBytes, maxParallelFetches, PlaybackDiagnosticsSettings.DEFAULTS);
        }

        public PlaybackSettings(
                Path workDirectory,
                Path cacheRoot,
                long cacheMaxBytes,
                Duration preloadAhead,
                Duration retainBehind,
                Duration minimumResumeBuffer,
                long memoryBudgetBytes,
                long diskBudgetBytes,
                int maxParallelFetches,
                PlaybackDiagnosticsSettings diagnostics) {
            this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
            this.workDirectory = absolute(workDirectory, "workDirectory");
            this.cacheRoot = absolute(cacheRoot, "cacheRoot");
            this.cacheMaxBytes = positive(cacheMaxBytes, "cacheMaxBytes");
            this.preloadAhead = requirePositive(preloadAhead, "preloadAhead");
            this.retainBehind = requirePositive(retainBehind, "retainBehind");
            this.minimumResumeBuffer = requirePositive(
                    minimumResumeBuffer, "minimumResumeBuffer");
            this.memoryBudgetBytes = positive(memoryBudgetBytes, "memoryBudgetBytes");
            this.diskBudgetBytes = positive(diskBudgetBytes, "diskBudgetBytes");
            if (maxParallelFetches <= 0) {
                throw new IllegalArgumentException("maxParallelFetches must be positive");
            }
            this.maxParallelFetches = maxParallelFetches;
        }

        public Path workDirectory() { return workDirectory; }
        public Path cacheRoot() { return cacheRoot; }
        public long cacheMaxBytes() { return cacheMaxBytes; }
        public Duration preloadAhead() { return preloadAhead; }
        public Duration retainBehind() { return retainBehind; }
        public Duration minimumResumeBuffer() { return minimumResumeBuffer; }
        public long memoryBudgetBytes() { return memoryBudgetBytes; }
        public long diskBudgetBytes() { return diskBudgetBytes; }
        public int maxParallelFetches() { return maxParallelFetches; }
        public PlaybackDiagnosticsSettings diagnostics() { return diagnostics; }

        @Override
        public String toString() {
            return "PlaybackSettings[workDirectory=<configured>, cacheRoot=<configured>, cacheMaxBytes="
                    + cacheMaxBytes + ']';
        }
    }

    /** Runtime lifecycle settings that are independent from replay content. */
    public static final class ShutdownSettings {
        private final Duration timeout;

        public ShutdownSettings(Duration timeout) {
            this.timeout = requirePositive(timeout, "timeout");
        }

        public Duration timeout() {
            return timeout;
        }

        @Override
        public String toString() {
            return "ShutdownSettings[timeout=" + timeout + ']';
        }
    }

    private static String requireNonBlank(String value, String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
        return value;
    }

    private static String requireOptionalName(String value, String name) {
        Objects.requireNonNull(value, name);
        if (!value.isEmpty() && !value.matches("[A-Za-z_][A-Za-z0-9_]*")) {
            throw new IllegalArgumentException(name + " must be a valid environment name");
        }
        return value;
    }

    private static Duration requirePositive(Duration value, String name) {
        Objects.requireNonNull(value, name);
        if (value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException(name + " must be positive");
        }
        return value;
    }

    private static long positive(long value, String name) {
        if (value <= 0L) {
            throw new IllegalArgumentException(name + " must be positive");
        }
        return value;
    }

    private static Path absolute(Path value, String name) {
        return Objects.requireNonNull(value, name).toAbsolutePath().normalize();
    }
}
