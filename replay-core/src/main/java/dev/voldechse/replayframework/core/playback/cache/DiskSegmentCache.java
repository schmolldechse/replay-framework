package dev.voldechse.replayframework.core.playback.cache;

import dev.voldechse.replayframework.core.artifact.ArtifactIntegrityVerifier;
import dev.voldechse.replayframework.core.artifact.ReplayArtifactReader;
import dev.voldechse.replayframework.core.diagnostics.ReplayDiagnostics;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;

import java.io.IOException;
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
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

/** Shared, integrity-checked disk cache for complete immutable replay segments. */
public final class DiskSegmentCache implements SegmentCache, AutoCloseable {

    private static final String SEGMENT_SUFFIX = ".segment";
    private static final Pattern SEGMENT_FILE = Pattern.compile("[0-9a-f]{64}\\.segment");

    private final Path cacheRoot;
    private final Path segmentsRoot;
    private final Path inflightRoot;
    private final long maxBytes;
    private final ReplayArtifactReader artifactReader;
    private final Executor ioExecutor;
    private final ArtifactIntegrityVerifier integrityVerifier = new ArtifactIntegrityVerifier();
    private final ReplayDiagnostics diagnostics;
    private final Object lock = new Object();
    private final LinkedHashMap<String, CacheEntry> entries = new LinkedHashMap<>(16, 0.75f, true);
    private final ConcurrentHashMap<String, CompletableFuture<CacheEntry>> inFlight =
            new ConcurrentHashMap<>();
    private final AtomicBoolean closed = new AtomicBoolean();
    private long currentBytes;

    /**
     * Creates a shared cache rooted at the supplied directory.
     *
     * @param cacheRoot cache root owned by this instance
     * @param maxBytes maximum persistent cache bytes
     * @param artifactReader verified replay artifact reader
     * @param ioExecutor executor for file and digest work
     */
    public DiskSegmentCache(
            Path cacheRoot,
            long maxBytes,
            ReplayArtifactReader artifactReader,
            Executor ioExecutor) {
        this(cacheRoot, maxBytes, artifactReader, ioExecutor, new ReplayDiagnostics());
    }

    public DiskSegmentCache(
            Path cacheRoot,
            long maxBytes,
            ReplayArtifactReader artifactReader,
            Executor ioExecutor,
            ReplayDiagnostics diagnostics) {
        this.cacheRoot = Objects.requireNonNull(cacheRoot, "cacheRoot")
                .toAbsolutePath()
                .normalize();
        if (maxBytes <= 0L) {
            throw new IllegalArgumentException("maxBytes must be positive");
        }
        this.maxBytes = maxBytes;
        this.artifactReader = Objects.requireNonNull(artifactReader, "artifactReader");
        this.ioExecutor = Objects.requireNonNull(ioExecutor, "ioExecutor");
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
        this.segmentsRoot = this.cacheRoot.resolve("segments").normalize();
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
     * the cache is created, so every inflight file is a leftover; the complete segments enter the
     * index oldest first and the budget is enforced before the first lookup.
     */
    private void adoptDisk() {
        try (var leftovers = Files.newDirectoryStream(inflightRoot)) {
            for (Path leftover : leftovers) {
                deleteIfSafe(leftover, inflightRoot);
            }
            List<Stored> stored = new ArrayList<>();
            try (var files = Files.newDirectoryStream(segmentsRoot)) {
                for (Path file : files) {
                    String name = file.getFileName().toString();
                    if (!isRegularNonSymlink(file) || !SEGMENT_FILE.matcher(name).matches()) {
                        deleteIfSafe(file, segmentsRoot);
                        continue;
                    }
                    stored.add(new Stored(
                            name.substring(0, name.length() - SEGMENT_SUFFIX.length()),
                            file,
                            Files.size(file),
                            Files.getLastModifiedTime(file).toMillis()));
                }
            }
            stored.sort(Comparator.comparingLong(Stored::modifiedMillis));
            synchronized (lock) {
                for (Stored segment : stored) {
                    entries.put(segment.digest(), new CacheEntry(
                            segment.digest(), segment.path(), segment.sizeBytes(), true));
                    currentBytes = addExact(currentBytes, segment.sizeBytes());
                }
                evictForLocked(0L);
            }
        } catch (IOException exception) {
            throw new UncheckedIOException("could not index the replay cache", exception);
        }
    }

    private record Stored(String digest, Path path, long sizeBytes, long modifiedMillis) {
    }

    /** Ensures one verified segment is available and returns a lease for it. */
    @Override
    public CompletionStage<CacheEntryLease> ensureAvailable(
            ReplayArtifactReader.VerifiedReplay replay,
            SegmentRef segment) {
        try {
            SegmentCache.requireManifestMember(replay, segment);
            ensureOpen();
        } catch (RuntimeException exception) {
            return CompletableFuture.failedFuture(exception);
        }

        return CompletableFuture.supplyAsync(
                        () -> findValidPersistentHit(replay, segment),
                        ioExecutor)
                .thenCompose(hit -> hit != null
                        ? CompletableFuture.completedFuture(hit)
                        : joinOrStartFetch(replay, segment));
    }

    /** Prevents new operations while allowing active leases to finish. */
    @Override
    public void close() {
        closed.set(true);
    }

    private CacheEntryLease findValidPersistentHit(
            ReplayArtifactReader.VerifiedReplay replay,
            SegmentRef segment) {
        String digest = segment.artifact().sha256();
        CacheEntry entry;
        synchronized (lock) {
            if (closed.get()) {
                throw new IllegalStateException("replay segment cache is closed");
            }
            entry = entries.get(digest);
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
            if (entries.get(entry.sha256) == entry) {
                entries.remove(entry.sha256);
                currentBytes = subtractExact(currentBytes, entry.sizeBytes);
            }
            if (entry.leases == 0) {
                deleteIfSafe(entry.path, segmentsRoot);
            }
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

    private CompletionStage<CacheEntryLease> joinOrStartFetch(
            ReplayArtifactReader.VerifiedReplay replay,
            SegmentRef segment) {
        String digest = segment.artifact().sha256();
        diagnostics.cacheMiss();
        CompletableFuture<CacheEntry> future = inFlight.computeIfAbsent(
                digest,
                ignored -> startFetch(replay, segment, digest));
        return future.thenApplyAsync(this::lease, ioExecutor);
    }

    private CompletableFuture<CacheEntry> startFetch(
            ReplayArtifactReader.VerifiedReplay replay,
            SegmentRef segment,
            String digest) {
        AtomicReference<Path> temporaryPath = new AtomicReference<>();
        CompletableFuture<CacheEntry> future = CompletableFuture
                .supplyAsync(() -> createTemporaryPath(digest), ioExecutor)
                .thenCompose(path -> {
                    temporaryPath.set(path);
                    return artifactReader.fetchVerified(
                                    replay,
                                    segment.artifact(),
                                    path)
                            .thenApplyAsync(
                                    fetched -> registerFetched(
                                            digest,
                                            segment.artifact(),
                                            path,
                                            fetched),
                                    ioExecutor);
                });
        future.whenCompleteAsync((entry, failure) -> {
            Path path = temporaryPath.get();
            if (failure != null || entry == null || (entry != null && entry.persistent)) {
                if (path != null) {
                    deleteIfSafe(path, inflightRoot);
                }
            }
            inFlight.remove(digest, future);
        }, ioExecutor);
        return future;
    }

    private CacheEntry registerFetched(
            String digest,
            ReplayManifest.ArtifactFile artifact,
            Path temporaryPath,
            Path fetchedPath) {
        Path normalizedFetched = fetchedPath.toAbsolutePath().normalize();
        Path normalizedTemporary = temporaryPath.toAbsolutePath().normalize();
        if (!normalizedFetched.equals(normalizedTemporary)) {
            deleteIfSafe(normalizedTemporary, inflightRoot);
            throw new CacheReadException("artifact reader returned an unexpected cache path");
        }
        try {
            integrityVerifier.verify(normalizedFetched, artifact);
        } catch (IOException exception) {
            deleteIfSafe(normalizedFetched, inflightRoot);
            throw new CacheReadException("fetched segment failed cache verification", exception);
        }

        synchronized (lock) {
            if (closed.get()) {
                deleteIfSafe(normalizedFetched, inflightRoot);
                throw new CacheReadException("replay segment cache is closed");
            }
            CacheEntry existing = entries.get(digest);
            if (existing != null && existing.path.equals(persistentPath(digest))) {
                deleteIfSafe(normalizedFetched, inflightRoot);
                return existing;
            }

            long sizeBytes = artifact.sizeBytes();
            if (sizeBytes > maxBytes) {
                return new CacheEntry(digest, normalizedFetched, sizeBytes, false);
            }

            evictForLocked(sizeBytes);
            if (!canFitLocked(sizeBytes)) {
                return new CacheEntry(digest, normalizedFetched, sizeBytes, false);
            }

            Path destination = persistentPath(digest);
            if (Files.exists(destination, LinkOption.NOFOLLOW_LINKS)
                    && Files.isSymbolicLink(destination)) {
                deleteIfSafe(normalizedFetched, inflightRoot);
                throw new CacheReadException("refusing to replace symbolic cache entry");
            }
            moveAtomically(normalizedFetched, destination);
            CacheEntry created = new CacheEntry(digest, destination, sizeBytes, true);
            entries.put(digest, created);
            currentBytes = addExact(currentBytes, sizeBytes);
            return created;
        }
    }

    private void release(CacheEntry entry) {
        synchronized (lock) {
            if (entry.leases > 0) {
                entry.leases--;
            }
            if (!entry.persistent && entry.leases == 0) {
                deleteIfSafe(entry.path, inflightRoot);
            }
        }
    }

    private void evictForLocked(long requiredBytes) {
        while (!canFitLocked(requiredBytes)) {
            Iterator<java.util.Map.Entry<String, CacheEntry>> iterator = entries.entrySet().iterator();
            CacheEntry victim = null;
            String victimDigest = null;
            while (iterator.hasNext()) {
                java.util.Map.Entry<String, CacheEntry> candidate = iterator.next();
                if (candidate.getValue().leases == 0) {
                    victim = candidate.getValue();
                    victimDigest = candidate.getKey();
                    iterator.remove();
                    break;
                }
            }
            if (victim == null) {
                return;
            }
            currentBytes = subtractExact(currentBytes, victim.sizeBytes);
            deleteIfSafe(victim.path, segmentsRoot);
            if (victimDigest == null) {
                return;
            }
        }
    }

    private boolean canFitLocked(long requiredBytes) {
        return requiredBytes <= maxBytes - currentBytes;
    }

    private CacheEntryLease lease(CacheEntry entry) {
        synchronized (lock) {
            if (closed.get()) {
                throw new IllegalStateException("replay segment cache is closed");
            }
            entry.leases++;
            return entry.lease(() -> release(entry), true);
        }
    }

    private Path persistentPath(String digest) {
        if (!digest.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("segment SHA-256 is not canonical");
        }
        Path path = segmentsRoot.resolve(digest + ".segment").normalize();
        if (!path.startsWith(segmentsRoot)) {
            throw new IllegalArgumentException("segment cache path escapes cache root");
        }
        return path;
    }

    private Path createTemporaryPath(String digest) {
        try {
            return Files.createTempFile(inflightRoot, digest + "-", ".download")
                    .toAbsolutePath()
                    .normalize();
        } catch (IOException exception) {
            throw new UncheckedIOException("could not create replay cache download", exception);
        }
    }

    private void moveAtomically(Path source, Path destination) {
        try {
            Files.move(
                    source,
                    destination,
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException exception) {
            try {
                Files.move(source, destination, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException fallback) {
                throw new CacheReadException("could not publish replay cache entry", fallback);
            }
        } catch (IOException exception) {
            throw new CacheReadException("could not publish replay cache entry", exception);
        }
    }

    private void ensureOpen() {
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
            throw new IOException("cache root must not be a symbolic link: " + path);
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

    private static long addExact(long left, long right) {
        try {
            return Math.addExact(left, right);
        } catch (ArithmeticException exception) {
            throw new CacheReadException("replay cache byte counter overflow", exception);
        }
    }

    private static long subtractExact(long left, long right) {
        try {
            return Math.subtractExact(left, right);
        } catch (ArithmeticException exception) {
            throw new CacheReadException("replay cache byte counter underflow", exception);
        }
    }

    private static class CacheEntry {
        private final String sha256;
        private final Path path;
        private final long sizeBytes;
        private final boolean persistent;
        private int leases;

        private CacheEntry(String sha256, Path path, long sizeBytes, boolean persistent) {
            this.sha256 = sha256;
            this.path = path.toAbsolutePath().normalize();
            this.sizeBytes = sizeBytes;
            this.persistent = persistent;
        }

        private CacheEntryLease lease(Runnable release, boolean fetched) {
            return new CacheEntryLease(
                    path,
                    sha256,
                    sizeBytes,
                    persistent,
                    fetched,
                    release);
        }
    }

    private static final class CacheReadException extends RuntimeException {
        private CacheReadException(String message) {
            super(message);
        }

        private CacheReadException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
