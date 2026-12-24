package dev.voldechse.replayframework.core.reading.cache;

import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.core.artifact.ArtifactIntegrityVerifier;
import dev.voldechse.replayframework.core.artifact.ReplayArtifactReader;
import dev.voldechse.replayframework.core.async.Background;
import dev.voldechse.replayframework.core.diagnostics.ReplayDiagnostics;
import dev.voldechse.replayframework.core.replay.removal.LocalReplayData;
import dev.voldechse.replayframework.core.replay.removal.ReplayDirectories;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.UncheckedIOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Shared, integrity-checked disk cache for complete immutable replay segments.
 *
 * <p>The segments of a replay lie in a directory of their own, so they can be
 * removed when the replay is deleted.</p>
 */
public final class DiskSegmentCache implements SegmentCache, LocalReplayData, AutoCloseable {

    private static final String SEGMENT_SUFFIX = ".segment";
    private static final Pattern SEGMENT_FILE = Pattern.compile("[0-9a-f]{64}\\.segment");

    private final Path cacheRoot;
    private final Path segmentsRoot;
    private final ReplayDirectories replayDirectories;
    private final Path inflightRoot;
    private final long maxBytes;
    private final ReplayArtifactReader artifactReader;
    private final ArtifactIntegrityVerifier integrityVerifier = new ArtifactIntegrityVerifier();
    private final ReplayDiagnostics diagnostics;
    private final Object lock = new Object();
    private final LinkedHashMap<SegmentKey, CacheEntry> entries = new LinkedHashMap<>(16, 0.75f, true);
    private final ConcurrentHashMap<SegmentKey, CompletableFuture<CacheEntry>> inFlight =
            new ConcurrentHashMap<>();
    private final AtomicBoolean closed = new AtomicBoolean();
    private long currentBytes;

    /**
     * Creates a shared cache rooted at the supplied directory.
     *
     * @param cacheRoot cache root owned by this instance
     * @param maxBytes maximum persistent cache bytes
     * @param artifactReader verified replay artifact reader
     */
    public DiskSegmentCache(
            Path cacheRoot,
            long maxBytes,
            ReplayArtifactReader artifactReader) {
        this(cacheRoot, maxBytes, artifactReader, new ReplayDiagnostics());
    }

    public DiskSegmentCache(
            Path cacheRoot,
            long maxBytes,
            ReplayArtifactReader artifactReader,
            ReplayDiagnostics diagnostics) {
        this.cacheRoot = Objects.requireNonNull(cacheRoot, "cacheRoot")
                .toAbsolutePath()
                .normalize();
        if (maxBytes <= 0L) {
            throw new IllegalArgumentException("maxBytes must be positive");
        }
        this.maxBytes = maxBytes;
        this.artifactReader = Objects.requireNonNull(artifactReader, "artifactReader");
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
        this.segmentsRoot = this.cacheRoot.resolve("segments").normalize();
        this.replayDirectories = new ReplayDirectories(segmentsRoot);
        this.inflightRoot = this.cacheRoot.resolve("inflight").normalize();
        if (!segmentsRoot.startsWith(this.cacheRoot)
                || !inflightRoot.startsWith(this.cacheRoot)) {
            throw new IllegalArgumentException("cache directories must remain below cacheRoot");
        }
        try {
            rejectSymbolicLink(this.cacheRoot);
            Files.createDirectories(this.segmentsRoot);
            Files.createDirectories(this.inflightRoot);
            rejectSymbolicLink(this.segmentsRoot);
            rejectSymbolicLink(this.inflightRoot);
        } catch (IOException exception) {
            throw new UncheckedIOException("could not create replay cache directories", exception);
        }
        adoptDisk();
    }

    /**
     * Makes the disk the single source of the cache's contents: no download can be running when
     * the cache is created, so every inflight file is a leftover. The complete segments enter the
     * index oldest first and the budget is enforced before the first lookup.
     */
    private void adoptDisk() {
        try (var leftovers = Files.newDirectoryStream(inflightRoot)) {
            for (Path leftover : leftovers) {
                deleteIfSafe(leftover, inflightRoot);
            }
            List<Stored> stored = new ArrayList<>();
            try (var directories = Files.newDirectoryStream(segmentsRoot)) {
                for (Path directory : directories) {
                    Optional<ReplayId> replay = replayDirectories.replay(directory);
                    if (replay.isEmpty()) {
                        deleteIfSafe(directory, segmentsRoot);
                    } else {
                        stored.addAll(storedSegments(replay.get(), directory));
                    }
                }
            }
            stored.sort(Comparator.comparingLong(Stored::modifiedMillis));
            synchronized (lock) {
                for (Stored segment : stored) {
                    entries.put(segment.key(), new CacheEntry(
                            segment.key(), segment.path(), segment.sizeBytes(), true));
                    currentBytes = Math.addExact(currentBytes, segment.sizeBytes());
                }
                evictForLocked(0L);
            }
        } catch (IOException exception) {
            throw new UncheckedIOException("could not index the replay cache", exception);
        }
    }

    /** The segments in the directory of a replay. Other files are deleted, and so is an empty directory. */
    private List<Stored> storedSegments(ReplayId replay, Path directory) throws IOException {
        List<Stored> stored = new ArrayList<>();
        try (var files = Files.newDirectoryStream(directory)) {
            for (Path file : files) {
                String name = file.getFileName().toString();
                if (!isRegularNonSymlink(file) || !SEGMENT_FILE.matcher(name).matches()) {
                    deleteIfSafe(file, directory);
                    continue;
                }
                stored.add(new Stored(
                        new SegmentKey(replay, name.substring(0, name.length() - SEGMENT_SUFFIX.length())),
                        file,
                        Files.size(file),
                        Files.getLastModifiedTime(file).toMillis()));
            }
        }
        if (stored.isEmpty()) {
            deleteIfSafe(directory, segmentsRoot);
        }
        return stored;
    }

    private record Stored(SegmentKey key, Path path, long sizeBytes, long modifiedMillis) {
    }

    /** A segment of a replay, by the digest of its content. */
    private record SegmentKey(ReplayId replay, String sha256) {
    }

    /**
     * Ensures one verified segment is available and returns a lease for it.
     * Callers that ask for a segment while it is downloaded share that download.
     */
    @Override
    public CacheEntryLease ensureAvailable(
            ReplayArtifactReader.VerifiedReplay replay,
            SegmentRef segment) throws IOException {
        SegmentCache.requireManifestMember(replay, segment);
        while (true) {
            CacheEntryLease lease = findValidPersistentHit(replay, segment);
            if (lease == null) {
                diagnostics.cacheMiss();
                lease = fetchOrJoin(replay, segment);
            }
            if (lease != null) {
                return lease;
            }
            // What another caller downloaded was given up before this one could hold it.
        }
    }

    /** The replays with cached segments. */
    @Override
    public Set<ReplayId> replays() {
        synchronized (lock) {
            return entries.keySet().stream().map(SegmentKey::replay).collect(Collectors.toSet());
        }
    }

    /** Removes the segments of a deleted replay. A segment that is being read is removed when it is released. */
    @Override
    public void drop(ReplayId replay) {
        synchronized (lock) {
            Iterator<CacheEntry> segments = entries.values().iterator();
            while (segments.hasNext()) {
                CacheEntry entry = segments.next();
                if (entry.key.replay().equals(replay)) {
                    segments.remove();
                    currentBytes = Math.subtractExact(currentBytes, entry.sizeBytes);
                    deleteUnused(entry);
                }
            }
        }
    }

    /** Prevents new operations while allowing active leases to finish. */
    @Override
    public void close() {
        closed.set(true);
    }

    private CacheEntryLease findValidPersistentHit(
            ReplayArtifactReader.VerifiedReplay replay,
            SegmentRef segment) {
        CacheEntry entry;
        synchronized (lock) {
            requireOpen();
            entry = entries.get(keyOf(replay, segment.artifact()));
            if (entry == null) {
                return null;
            }
            // Held while the file is verified, so it cannot be evicted underneath.
            entry.leases++;
        }

        boolean valid = isRegularNonSymlink(entry.path);
        if (valid) {
            try {
                integrityVerifier.verify(entry.path, segment.artifact());
            } catch (IOException exception) {
                valid = false;
            }
        }
        if (!valid) {
            discard(entry);
            return null;
        }
        touch(entry.path);
        diagnostics.cacheHit();
        return entry.lease(() -> release(entry), false);
    }

    /** Drops an entry whose file is gone or no longer matches its digest. */
    private void discard(CacheEntry entry) {
        synchronized (lock) {
            entry.leases--;
            if (entries.get(entry.key) == entry) {
                entries.remove(entry.key);
                currentBytes = Math.subtractExact(currentBytes, entry.sizeBytes);
            }
            deleteUnused(entry);
        }
    }

    /** Keeps the recency of a hit on the file, so the eviction order survives a restart. */
    private static void touch(Path path) {
        try {
            Files.setLastModifiedTime(path, FileTime.fromMillis(System.currentTimeMillis()));
        } catch (IOException ignored) {
            // Only the eviction order after a restart depends on it.
        }
    }

    private CacheEntryLease fetchOrJoin(
            ReplayArtifactReader.VerifiedReplay replay,
            SegmentRef segment) throws IOException {
        SegmentKey key = keyOf(replay, segment.artifact());
        CompletableFuture<CacheEntry> own = new CompletableFuture<>();
        CompletableFuture<CacheEntry> running = inFlight.putIfAbsent(key, own);
        if (running != null) {
            return join(running);
        }
        try {
            CacheEntry entry = fetch(replay, segment.artifact());
            own.complete(entry);
            return entry.lease(() -> release(entry), true);
        } catch (Throwable failure) {
            own.completeExceptionally(Thread.currentThread().isInterrupted()
                    ? new InterruptedIOException("the download was given up")
                    : failure);
            throw failure;
        } finally {
            inFlight.remove(key, own);
        }
    }

    private CacheEntryLease join(CompletableFuture<CacheEntry> running) throws IOException {
        CacheEntry entry;
        try {
            entry = Background.await(running);
        } catch (InterruptedIOException interrupted) {
            if (Thread.currentThread().isInterrupted()) {
                throw interrupted;
            }
            // Only the caller that was downloading has given up.
            return null;
        }
        synchronized (lock) {
            requireOpen();
            boolean present = entry.persistent ? entries.get(entry.key) == entry : entry.leases > 0;
            if (!present) {
                return null;
            }
            entry.leases++;
            return entry.lease(() -> release(entry), true);
        }
    }

    /** Downloads a segment. The entry is held for the caller. */
    private CacheEntry fetch(
            ReplayArtifactReader.VerifiedReplay replay,
            ReplayManifest.ArtifactFile artifact) throws IOException {
        Path download = Files.createTempFile(inflightRoot, artifact.sha256() + "-", ".download")
                .toAbsolutePath()
                .normalize();
        boolean kept = false;
        try {
            artifactReader.fetchVerified(replay, artifact, download);
            CacheEntry entry = register(keyOf(replay, artifact), artifact.sizeBytes(), download);
            kept = !entry.persistent;
            return entry;
        } finally {
            if (!kept) {
                deleteIfSafe(download, inflightRoot);
            }
        }
    }

    /** Takes a verified download into the cache. One that does not fit stays where it is until it is released. */
    private CacheEntry register(SegmentKey key, long sizeBytes, Path download) throws IOException {
        synchronized (lock) {
            requireOpen();
            CacheEntry existing = entries.get(key);
            if (existing != null) {
                existing.leases++;
                return existing;
            }
            evictForLocked(sizeBytes);
            CacheEntry created;
            if (canFitLocked(sizeBytes)) {
                Path destination = persistentPath(key);
                if (Files.isSymbolicLink(destination)) {
                    throw new IOException("refusing to replace symbolic cache entry");
                }
                moveAtomically(download, destination);
                created = new CacheEntry(key, destination, sizeBytes, true);
                entries.put(key, created);
                currentBytes = Math.addExact(currentBytes, sizeBytes);
            } else {
                created = new CacheEntry(key, download, sizeBytes, false);
            }
            created.leases++;
            return created;
        }
    }

    private void release(CacheEntry entry) {
        synchronized (lock) {
            if (entry.leases > 0) {
                entry.leases--;
            }
            deleteUnused(entry);
        }
    }

    /**
     * Deletes the file of an entry the cache no longer has, when it is no longer read. The caller
     * holds the lock.
     */
    private void deleteUnused(CacheEntry entry) {
        if (entry.leases > 0) {
            return;
        }
        if (!entry.persistent) {
            deleteIfSafe(entry.path, inflightRoot);
        } else if (!entries.containsKey(entry.key)) {
            // A segment fetched again meanwhile lies in the same file and keeps it.
            Path directory = replayDirectories.of(entry.key.replay());
            deleteIfSafe(entry.path, directory);
            // Only deletes a directory without files.
            deleteIfSafe(directory, segmentsRoot);
        }
    }

    private void evictForLocked(long requiredBytes) {
        Iterator<CacheEntry> oldestFirst = entries.values().iterator();
        while (requiredBytes <= maxBytes && !canFitLocked(requiredBytes) && oldestFirst.hasNext()) {
            CacheEntry entry = oldestFirst.next();
            if (entry.leases == 0) {
                oldestFirst.remove();
                currentBytes = Math.subtractExact(currentBytes, entry.sizeBytes);
                deleteUnused(entry);
            }
        }
    }

    private boolean canFitLocked(long requiredBytes) {
        return requiredBytes <= maxBytes - currentBytes;
    }

    private static SegmentKey keyOf(
            ReplayArtifactReader.VerifiedReplay replay, ReplayManifest.ArtifactFile artifact) {
        return new SegmentKey(replay.replayId(), artifact.sha256());
    }

    /** Where a segment is kept. Creates the directory of its replay. */
    private Path persistentPath(SegmentKey key) throws IOException {
        if (!key.sha256().matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("segment SHA-256 is not canonical");
        }
        Path directory = replayDirectories.of(key.replay());
        rejectSymbolicLink(directory);
        return Files.createDirectories(directory).resolve(key.sha256() + SEGMENT_SUFFIX);
    }

    private static void moveAtomically(Path source, Path destination) throws IOException {
        try {
            Files.move(source, destination, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException exception) {
            Files.move(source, destination, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private void requireOpen() {
        if (closed.get()) {
            throw new IllegalStateException("replay segment cache is closed");
        }
    }

    private static boolean isRegularNonSymlink(Path path) {
        return Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)
                && !Files.isSymbolicLink(path);
    }

    private static void rejectSymbolicLink(Path path) throws IOException {
        if (Files.exists(path, LinkOption.NOFOLLOW_LINKS) && Files.isSymbolicLink(path)) {
            throw new IOException("a cache directory must not be a symbolic link: " + path);
        }
    }

    private static void deleteIfSafe(Path path, Path parent) {
        Path normalized = path.toAbsolutePath().normalize();
        Path normalizedParent = parent.toAbsolutePath().normalize();
        if (!normalized.getParent().equals(normalizedParent)) {
            return;
        }
        try {
            Files.deleteIfExists(normalized);
        } catch (IOException ignored) {
            // Cleanup must not replace the original read or decode result.
        }
    }

    private static final class CacheEntry {
        private final SegmentKey key;
        private final Path path;
        private final long sizeBytes;
        private final boolean persistent;
        private int leases;

        private CacheEntry(SegmentKey key, Path path, long sizeBytes, boolean persistent) {
            this.key = key;
            this.path = path.toAbsolutePath().normalize();
            this.sizeBytes = sizeBytes;
            this.persistent = persistent;
        }

        private CacheEntryLease lease(Runnable release, boolean fetched) {
            return new CacheEntryLease(
                    path,
                    key.sha256(),
                    sizeBytes,
                    persistent,
                    fetched,
                    release);
        }
    }
}
