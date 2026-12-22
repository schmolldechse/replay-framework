package dev.voldechse.replayframework.runtime.config;

import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.core.playback.metrics.PlaybackDiagnosticsSettings;
import dev.voldechse.replayframework.storage.provider.Secret;
import dev.voldechse.replayframework.storage.provider.StorageProvider;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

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
     * @param relayToken where the token of the relay is kept; without it no
     *                   browser session can be opened
     */
    public record ViewerSettings(Optional<URI> url, Optional<URI> relayUrl, Optional<Secret> relayToken) {

        /** No viewer. */
        public static final ViewerSettings NONE =
                new ViewerSettings(Optional.empty(), Optional.empty(), Optional.empty());

        public ViewerSettings {
            Objects.requireNonNull(url, "url");
            Objects.requireNonNull(relayUrl, "relayUrl");
            Objects.requireNonNull(relayToken, "relayToken");
            url.ifPresent(address -> {
                requireWebAddress(address, "viewerUrl");
                requireDecryptingBrowsers(address);
            });
            relayUrl.ifPresent(address -> {
                String scheme = String.valueOf(address.getScheme()).toLowerCase(Locale.ROOT);
                if (!Set.of("http", "https", "ws", "wss").contains(scheme) || address.getHost() == null
                        || address.getUserInfo() != null || address.getQuery() != null
                        || address.getFragment() != null) {
                    throw new IllegalArgumentException("relay.url must be an http, https, ws or wss address "
                            + "without credentials, query or fragment");
                }
            });
            if (relayUrl.isPresent() && relayToken.isEmpty()) {
                throw new IllegalArgumentException("relay.url needs relay.token");
            }
            if (relayToken.isPresent() && url.isEmpty()) {
                throw new IllegalArgumentException("relay.token needs viewerUrl");
            }
        }
    }

    /**
     * Browsers decrypt on https and on the machine they run on, and nowhere
     * else; a link to any other address could never be opened.
     */
    private static void requireDecryptingBrowsers(URI url) {
        String host = url.getHost().toLowerCase(Locale.ROOT);
        boolean here = host.equals("localhost") || host.endsWith(".localhost")
                || host.equals("[::1]") || host.matches("127(\\.\\d{1,3}){3}");
        if (!"https".equalsIgnoreCase(url.getScheme()) && !here) {
            throw new IllegalArgumentException("viewerUrl must be an https address; "
                    + "over http, browsers decrypt on localhost only");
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

    /** PostgreSQL connection values and where the password is kept. */
    public static final class PostgresSettings {
        /** The parameters of the driver that carry one, such as {@code password} and {@code sslpassword}. */
        private static final Pattern PASSWORD_PARAMETER =
                Pattern.compile("[?&][^=&]*password=", Pattern.CASE_INSENSITIVE);

        private final String jdbcUrl;
        private final String username;
        private final Secret password;
        private final int minimumIdle;
        private final int maximumPoolSize;
        private final Duration connectionTimeout;
        private final Duration validationTimeout;
        private final Duration idleTimeout;
        private final Duration maxLifetime;
        private final Duration socketTimeout;
        private final Duration statementTimeout;

        public PostgresSettings(
                String jdbcUrl,
                String username,
                Secret password,
                int minimumIdle,
                int maximumPoolSize,
                Duration connectionTimeout,
                Duration validationTimeout,
                Duration idleTimeout,
                Duration maxLifetime,
                Duration socketTimeout,
                Duration statementTimeout) {
            this.jdbcUrl = requireNonBlank(jdbcUrl, "jdbcUrl");
            if (!this.jdbcUrl.startsWith("jdbc:postgresql:")) {
                throw new IllegalArgumentException("jdbcUrl must use the PostgreSQL JDBC scheme");
            }
            if (PASSWORD_PARAMETER.matcher(this.jdbcUrl).find()) {
                throw new IllegalArgumentException("jdbcUrl must not contain a password");
            }
            this.username = requireNonBlank(username, "username");
            this.password = Objects.requireNonNull(password, "password");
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
        }

        public String jdbcUrl() {
            return jdbcUrl;
        }

        public String username() {
            return username;
        }

        public Secret password() {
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

        @Override
        public String toString() {
            return "PostgresSettings["
                    + "jdbcUrl=" + jdbcUrl
                    + ", username=" + username
                    + ", password=" + password
                    + ", pool=" + maximumPoolSize
                    + ']';
        }
    }

    /**
     * The stores of this server.
     *
     * @param active the name of the store that receives new recordings
     * @param stores every store by its name, in the order of the file
     */
    public record StorageSettings(String active, Map<String, StoreSettings> stores) {
        /** Validates that new recordings have a store. */
        public StorageSettings {
            Objects.requireNonNull(active, "active");
            stores = Collections.unmodifiableMap(new LinkedHashMap<>(stores));
            if (!stores.containsKey(active)) {
                throw new IllegalArgumentException(
                        "active must name one of the stores " + stores.keySet() + ", got \"" + active + "\"");
            }
        }
    }

    /**
     * One store.
     *
     * @param provider opens stores of its type
     * @param values its settings, which fit the schema of the provider
     */
    public record StoreSettings(StorageProvider provider, Document values) {
        /** Validates the store. */
        public StoreSettings {
            Objects.requireNonNull(provider, "provider");
            Objects.requireNonNull(values, "values");
        }

        /** Names the type only; the values may tell where the store lies. */
        @Override
        public String toString() {
            return "StoreSettings[type=" + provider.type() + ']';
        }
    }

    public static final class RecordingSettings {
        private final Path workspaceRoot;
        private final long maxSegmentBytes;
        private final Duration maxSegmentDuration;
        private final Duration checkpointInterval;
        private final Duration checkpointTickBudget;
        private final long maxQueueBytes;
        private final Duration keepFailedWork;
        private final Duration publishRetryWindow;

        public RecordingSettings(
                Path workspaceRoot,
                long maxSegmentBytes,
                Duration maxSegmentDuration,
                Duration checkpointInterval,
                Duration checkpointTickBudget,
                long maxQueueBytes,
                Duration keepFailedWork,
                Duration publishRetryWindow) {
            this.workspaceRoot = absolute(workspaceRoot, "workspaceRoot");
            this.maxSegmentBytes = positive(maxSegmentBytes, "maxSegmentBytes");
            this.maxSegmentDuration = requirePositive(maxSegmentDuration, "maxSegmentDuration");
            this.checkpointInterval = requirePositive(checkpointInterval, "checkpointInterval");
            this.checkpointTickBudget = requirePositive(checkpointTickBudget, "checkpointTickBudget");
            this.maxQueueBytes = positive(maxQueueBytes, "maxQueueBytes");
            this.keepFailedWork = requirePositive(keepFailedWork, "keepFailedWork");
            this.publishRetryWindow = requirePositive(publishRetryWindow, "publishRetryWindow");
        }

        public Path workspaceRoot() { return workspaceRoot; }
        public long maxSegmentBytes() { return maxSegmentBytes; }
        public Duration maxSegmentDuration() { return maxSegmentDuration; }
        public Duration checkpointInterval() { return checkpointInterval; }
        public Duration checkpointTickBudget() { return checkpointTickBudget; }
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
        private final Duration maximumOutboundDelay;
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
                Duration maximumOutboundDelay,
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
            this.maximumOutboundDelay = requirePositive(maximumOutboundDelay, "maximumOutboundDelay");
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
        public Duration maximumOutboundDelay() { return maximumOutboundDelay; }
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
