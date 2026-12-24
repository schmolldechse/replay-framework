package dev.voldechse.replayframework.storage.s3;

import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.storage.ArtifactKey;
import dev.voldechse.replayframework.storage.ByteRange;
import dev.voldechse.replayframework.storage.ReplayStorage;
import dev.voldechse.replayframework.storage.StagingReplay;
import dev.voldechse.replayframework.storage.identity.StoreId;
import dev.voldechse.replayframework.storage.identity.StoreMarker;
import software.amazon.awssdk.core.exception.AbortedException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.core.sync.ResponseTransformer;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.CopyObjectRequest;
import software.amazon.awssdk.services.s3.model.DeleteObjectsRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.ObjectIdentifier;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.model.S3Object;

import java.io.EOFException;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.net.URLEncoder;
import java.nio.channels.FileChannel;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.logging.Level;
import java.util.logging.Logger;
import software.amazon.awssdk.services.s3.model.DeleteObjectsResponse;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;

/**
 * S3-compatible implementation of the internal replay storage port.
 *
 * <p>Every request blocks the virtual thread of the caller. An artifact is one
 * segment, checkpoint or index and far below the size S3 takes in one request.</p>
 */
public final class S3ReplayStorage implements ReplayStorage {

    private static final Logger LOGGER = Logger.getLogger(S3ReplayStorage.class.getName());
    private static final ArtifactKey MANIFEST_KEY = ArtifactKey.of("manifest.json");
    private static final String STAGE_LOCK = ".stage-lock";
    private static final String FETCH_PART_PREFIX = ".replay-storage-fetch-";
    private static final int DELETE_BATCH_SIZE = 1_000;
    /** The object exists already. */
    private static final int PRECONDITION_FAILED = 412;
    /** Another conditional write of the same object is going on. */
    private static final int CONFLICT = 409;

    private final S3Client client;
    private final S3StorageConfiguration configuration;
    private final Path forbiddenTargetRoot;
    private final ConcurrentHashMap<ReplayId, ReplayHandle> activeHandles =
            new ConcurrentHashMap<>();
    /** Every operation holds the read lock. Closing takes the write lock, so it waits for them. */
    private final ReentrantReadWriteLock operations = new ReentrantReadWriteLock();
    private boolean closed;

    /** Creates an S3 backend without a local target-root restriction. */
    public S3ReplayStorage(S3Client client, S3StorageConfiguration configuration) {
        this(client, configuration, null);
    }

    /** Creates an S3 backend with an optional local root used by backend contract tests. */
    public S3ReplayStorage(
            S3Client client,
            S3StorageConfiguration configuration,
            Path forbiddenTargetRoot) {
        this.client = Objects.requireNonNull(client, "client");
        this.configuration = Objects.requireNonNull(configuration, "configuration");
        this.forbiddenTargetRoot = forbiddenTargetRoot == null
                ? null
                : forbiddenTargetRoot.toAbsolutePath().normalize();
    }

    @Override
    public Optional<StoreId> identity() throws IOException {
        return whileOpen(this::readIdentity);
    }

    @Override
    public StoreId establishIdentity() throws IOException {
        return whileOpen(() -> {
            Optional<StoreId> carried = readIdentity();
            if (carried.isPresent()) {
                return carried.get();
            }
            StoreId created = StoreId.random();
            byte[] content = StoreMarker.encode(created);
            try {
                request(() -> client.putObject(
                        PutObjectRequest.builder()
                                .bucket(configuration.bucket())
                                .key(markerKey())
                                .ifNoneMatch("*")
                                .contentLength((long) content.length)
                                .build(),
                        RequestBody.fromBytes(content)));
                return created;
            } catch (S3Exception refused) {
                if (refused.statusCode() != PRECONDITION_FAILED && refused.statusCode() != CONFLICT) {
                    throw refused;
                }
                return readIdentity().orElseThrow(() ->
                        new IOException("another server is giving the store its identity", refused));
            }
        });
    }

    private Optional<StoreId> readIdentity() throws IOException {
        try {
            return Optional.of(StoreMarker.decode(request(() -> client.getObject(
                    GetObjectRequest.builder()
                            .bucket(configuration.bucket())
                            .key(markerKey())
                            .build(),
                    ResponseTransformer.toBytes())).asByteArray()));
        } catch (NoSuchKeyException absent) {
            return Optional.empty();
        }
    }

    @Override
    public StagingReplay stage(ReplayId replayId) throws IOException {
        Objects.requireNonNull(replayId, "replayId");
        return whileOpen(() -> {
            ReplayHandle handle = new ReplayHandle(this, replayId);
            if (activeHandles.putIfAbsent(replayId, handle) != null) {
                throw new FileAlreadyExistsException("staging already active: " + replayId);
            }
            boolean staged = false;
            handle.lock.writeLock().lock();
            try {
                if (headExists(publishedManifestKey(replayId))) {
                    throw new FileAlreadyExistsException("replay already published: " + replayId);
                }
                if (hasObjects(publishedPrefix(replayId))) {
                    throw new FileAlreadyExistsException("published replay already has objects: " + replayId);
                }
                if (hasObjects(stagingPrefix(replayId))) {
                    throw new FileAlreadyExistsException("stale staging exists: " + replayId);
                }
                request(() -> client.putObject(
                        PutObjectRequest.builder()
                                .bucket(configuration.bucket())
                                .key(stagingPrefix(replayId) + STAGE_LOCK)
                                .ifNoneMatch("*")
                                .contentLength(0L)
                                .build(),
                        RequestBody.fromBytes(new byte[0])));
                staged = true;
                return handle;
            } finally {
                handle.lock.writeLock().unlock();
                if (!staged) {
                    activeHandles.remove(replayId, handle);
                }
            }
        });
    }

    @Override
    public void put(StagingReplay staging, ArtifactKey key, Path source) throws IOException {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(source, "source");
        ReplayHandle handle = requireHandle(staging);
        whileOpen(() -> {
            handle.lock.readLock().lock();
            try {
                handle.requireOpen();
                Path file = regularFile(source);
                return request(() -> client.putObject(
                        PutObjectRequest.builder()
                                .bucket(configuration.bucket())
                                .key(stagingArtifactKey(handle.replayId, key))
                                .ifNoneMatch("*")
                                .contentLength(Files.size(file))
                                .build(),
                        RequestBody.fromFile(file)));
            } finally {
                handle.lock.readLock().unlock();
            }
        });
    }

    @Override
    public void publish(StagingReplay staging) throws IOException {
        ReplayHandle handle = requireHandle(staging);
        whileOpen(() -> {
            handle.lock.writeLock().lock();
            try {
                handle.requireOpen();
                copyToPublished(handle.replayId);
                handle.state = StorageState.PUBLISHED;
                activeHandles.remove(handle.replayId, handle);
                return null;
            } finally {
                handle.lock.writeLock().unlock();
            }
        });
    }

    /** Copies the artifacts first and the manifest last: it is what makes the replay visible. */
    private void copyToPublished(ReplayId replayId) throws IOException {
        List<String> staged = list(stagingPrefix(replayId));
        String manifest = stagingArtifactKey(replayId, MANIFEST_KEY);
        if (!staged.contains(manifest)) {
            throw new NoSuchFileException("manifest.json is missing from staging");
        }
        if (hasObjects(publishedPrefix(replayId))) {
            throw new FileAlreadyExistsException("published replay already has objects: " + replayId);
        }
        String stageLock = stagingPrefix(replayId) + STAGE_LOCK;
        for (String source : staged) {
            if (!source.equals(manifest) && !source.equals(stageLock)) {
                copy(source, publishedPrefix(replayId) + source.substring(stagingPrefix(replayId).length()));
            }
        }
        copy(manifest, publishedManifestKey(replayId));
        try {
            deleteKeys(staged);
        } catch (IOException | RuntimeException failure) {
            LOGGER.log(Level.WARNING, "S3 staging cleanup failed for replay " + replayId
                    + " (cause type: " + failure.getClass().getName() + ")");
        }
    }

    @Override
    public Path fetch(ReplayId replayId, ArtifactKey key, Optional<ByteRange> range, Path target)
            throws IOException {
        Objects.requireNonNull(replayId, "replayId");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(range, "range");
        Objects.requireNonNull(target, "target");
        return whileOpen(() -> {
            if (!headExists(publishedManifestKey(replayId))) {
                throw new NoSuchFileException("published replay does not exist: " + replayId);
            }
            Path normalized = prepareTarget(target);
            Path temporary = Files.createTempFile(normalized.getParent(), FETCH_PART_PREFIX, ".part");
            try {
                GetObjectRequest.Builder request = GetObjectRequest.builder()
                        .bucket(configuration.bucket())
                        .key(publishedArtifactKey(replayId, key));
                range.ifPresent(bytes -> request.range(
                        "bytes=" + bytes.startInclusive() + "-" + (bytes.endExclusive() - 1)));
                GetObjectResponse response;
                try (OutputStream output = Files.newOutputStream(temporary)) {
                    response = request(() -> client.getObject(
                            request.build(), ResponseTransformer.toOutputStream(output)));
                }
                long expected = range.map(ByteRange::length).orElse(response.contentLength());
                if (Files.size(temporary) != expected) {
                    throw new EOFException("fetched byte count does not match requested range");
                }
                forceFile(temporary);
                if (Files.isSymbolicLink(normalized)) {
                    throw new IOException("fetch target must not be symbolic");
                }
                Files.move(temporary, normalized,
                        StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                return normalized;
            } finally {
                Files.deleteIfExists(temporary);
            }
        });
    }

    @Override
    public boolean exists(ReplayId replayId, ArtifactKey key) throws IOException {
        Objects.requireNonNull(replayId, "replayId");
        Objects.requireNonNull(key, "key");
        return whileOpen(() -> headExists(publishedManifestKey(replayId))
                && headExists(publishedArtifactKey(replayId, key)));
    }

    @Override
    public void delete(ReplayId replayId) throws IOException {
        Objects.requireNonNull(replayId, "replayId");
        whileOpen(() -> {
            ReplayHandle handle = activeHandles.remove(replayId);
            if (handle != null) {
                // Waits for what still writes to the staging area.
                handle.lock.writeLock().lock();
                handle.state = StorageState.DELETED;
                handle.lock.writeLock().unlock();
            }
            List<String> keys = new ArrayList<>(list(stagingPrefix(replayId)));
            keys.addAll(list(publishedPrefix(replayId)));
            deleteKeys(keys);
            return null;
        });
    }

    @Override
    public void close() {
        operations.writeLock().lock();
        try {
            if (!closed) {
                closed = true;
                client.close();
            }
        } finally {
            operations.writeLock().unlock();
        }
    }

    private void copy(String source, String destination) throws IOException {
        request(() -> client.copyObject(CopyObjectRequest.builder()
                .bucket(configuration.bucket())
                .key(destination)
                .copySource(encodeCopySource(configuration.bucket(), source))
                .ifNoneMatch("*")
                .build()));
    }

    /** Every key with the prefix, in order. */
    private List<String> list(String prefix) throws IOException {
        return request(() -> client.listObjectsV2Paginator(ListObjectsV2Request.builder()
                .bucket(configuration.bucket())
                .prefix(prefix)
                .build()).contents().stream().map(S3Object::key).sorted().toList());
    }

    private boolean hasObjects(String prefix) throws IOException {
        return !request(() -> client.listObjectsV2(ListObjectsV2Request.builder()
                .bucket(configuration.bucket())
                .prefix(prefix)
                .maxKeys(1)
                .build())).contents().isEmpty();
    }

    private void deleteKeys(List<String> keys) throws IOException {
        for (int start = 0; start < keys.size(); start += DELETE_BATCH_SIZE) {
            List<ObjectIdentifier> batch = keys
                    .subList(start, Math.min(start + DELETE_BATCH_SIZE, keys.size())).stream()
                    .map(key -> ObjectIdentifier.builder().key(key).build())
                    .toList();
            DeleteObjectsResponse response = request(() -> client.deleteObjects(DeleteObjectsRequest.builder()
                    .bucket(configuration.bucket())
                    .delete(builder -> builder.objects(batch).quiet(true))
                    .build()));
            if (!response.errors().isEmpty()) {
                throw new IOException("S3 delete returned " + response.errors().size() + " object errors");
            }
        }
    }

    private boolean headExists(String key) throws IOException {
        try {
            request(() -> client.headObject(HeadObjectRequest.builder()
                    .bucket(configuration.bucket())
                    .key(key)
                    .build()));
            return true;
        } catch (S3Exception failure) {
            if (failure.statusCode() == 404) {
                return false;
            }
            throw failure;
        }
    }

    private static Path regularFile(Path source) throws IOException {
        Path normalized = source.toAbsolutePath().normalize();
        if (Files.isSymbolicLink(normalized)
                || !Files.isRegularFile(normalized, LinkOption.NOFOLLOW_LINKS)) {
            throw new NoSuchFileException("source is not a regular file: " + normalized);
        }
        return normalized;
    }

    private Path prepareTarget(Path target) throws IOException {
        Path normalized = target.toAbsolutePath().normalize();
        if (forbiddenTargetRoot != null && normalized.startsWith(forbiddenTargetRoot)) {
            throw new IOException("fetch target must be outside the backend storage root");
        }
        if (Files.isSymbolicLink(normalized)) {
            throw new IOException("fetch target must not be symbolic");
        }
        Path parent = normalized.getParent();
        if (parent == null) {
            throw new IOException("fetch target has no parent");
        }
        Files.createDirectories(parent);
        if (forbiddenTargetRoot != null
                && parent.toRealPath().startsWith(forbiddenTargetRoot.toRealPath())) {
            throw new IOException("fetch target must be outside the backend storage root");
        }
        return normalized;
    }

    private String markerKey() {
        return prefixWithSlash() + StoreMarker.FILE;
    }

    private String stagingPrefix(ReplayId replayId) {
        return prefixWithSlash() + ".staging/" + replayId + "/";
    }

    private String publishedPrefix(ReplayId replayId) {
        return prefixWithSlash() + "replays/" + replayId + "/";
    }

    private String stagingArtifactKey(ReplayId replayId, ArtifactKey key) {
        return stagingPrefix(replayId) + key.value();
    }

    private String publishedArtifactKey(ReplayId replayId, ArtifactKey key) {
        return publishedPrefix(replayId) + key.value();
    }

    private String publishedManifestKey(ReplayId replayId) {
        return publishedArtifactKey(replayId, MANIFEST_KEY);
    }

    private String prefixWithSlash() {
        return configuration.prefix().isEmpty() ? "" : configuration.prefix() + "/";
    }

    private ReplayHandle requireHandle(StagingReplay staging) {
        if (!(staging instanceof ReplayHandle handle) || handle.owner != this) {
            throw new IllegalArgumentException(
                    "staging handle belongs to another storage backend");
        }
        return handle;
    }

    private <T> T whileOpen(Operation<T> operation) throws IOException {
        operations.readLock().lock();
        try {
            if (closed) {
                throw new IllegalStateException("S3 storage is closed");
            }
            return operation.run();
        } finally {
            operations.readLock().unlock();
        }
    }

    /** Sends a request. Interrupting the caller ends it the way the storage contract says. */
    private static <T> T request(Operation<T> request) throws IOException {
        try {
            return request.run();
        } catch (AbortedException aborted) {
            Thread.currentThread().interrupt();
            InterruptedIOException interrupted = new InterruptedIOException("interrupted while waiting for S3");
            interrupted.initCause(aborted);
            throw interrupted;
        }
    }

    @FunctionalInterface
    private interface Operation<T> {
        T run() throws IOException;
    }

    private static String encodeCopySource(String bucket, String key) {
        String encodedKey = List.of(key.split("/", -1)).stream()
                .map(S3ReplayStorage::urlEncode)
                .reduce((left, right) -> left + "/" + right)
                .orElse("");
        return urlEncode(bucket) + "/" + encodedKey;
    }

    private static String urlEncode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static void forceFile(Path path) throws IOException {
        try (FileChannel channel = FileChannel.open(path, StandardOpenOption.WRITE)) {
            channel.force(true);
        }
    }

    private enum StorageState {
        /** The handle accepts new artifact uploads. */
        OPEN,
        /** The manifest was published and the handle is immutable. */
        PUBLISHED,
        /** Delete invalidated the handle and owns cleanup of both namespaces. */
        DELETED
    }

    private static final class ReplayHandle implements StagingReplay {
        private final S3ReplayStorage owner;
        private final ReplayId replayId;
        /** Uploads share it. Staging, publishing and deleting use it exclusively. */
        private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();
        private StorageState state = StorageState.OPEN;

        private ReplayHandle(S3ReplayStorage owner, ReplayId replayId) {
            this.owner = owner;
            this.replayId = replayId;
        }

        @Override
        public ReplayId replayId() {
            return replayId;
        }

        private void requireOpen() {
            if (state != StorageState.OPEN) {
                throw new IllegalStateException("staging handle is " + state);
            }
        }
    }
}
