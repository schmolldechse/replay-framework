package dev.voldechse.replayframework.storage.s3;

import com.adobe.testing.s3mock.junit5.S3MockExtension;
import dev.voldechse.replayframework.storage.ReplayStorage;
import dev.voldechse.replayframework.storage.ReplayStorageContract;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;

class S3ReplayStorageTest extends ReplayStorageContract {

    private static final String BUCKET = "replays";
    private static final List<S3ReplayStorage> backends = new CopyOnWriteArrayList<>();
    private static S3MockExtension server;
    private S3StorageConfiguration configuration;
    private Path forbiddenRoot;

    @BeforeAll
    static void startServer(@TempDir Path objects) {
        server = S3MockExtension.builder()
                .silent()
                .withSecureConnection(false)
                .withInitialBuckets(BUCKET)
                .withRootFolder(objects.toString())
                .build();
        server.start();
    }

    @Override
    protected ReplayStorage createStorage(Path root) {
        forbiddenRoot = root;
        configuration = S3StorageConfiguration.builder()
                .bucket(BUCKET)
                .prefix("contract-" + System.nanoTime())
                .region(Region.US_EAST_1)
                .endpointOverride(URI.create(server.getServiceEndpoint()))
                .pathStyleAccessEnabled(true)
                .maxAttempts(1)
                .baseBackoff(Duration.ofMillis(1))
                .maxBackoff(Duration.ofMillis(1))
                .build();
        return reopenStorage();
    }

    @Override
    protected ReplayStorage reopenStorage() {
        S3Client client = S3StorageProvider.client(configuration, StaticCredentialsProvider.create(
                AwsBasicCredentials.create("access", "secret")));
        S3ReplayStorage backend = new S3ReplayStorage(client, configuration, forbiddenRoot);
        backends.add(backend);
        return backend;
    }

    @AfterAll
    static void closeBackendsAndStopServer() throws IOException {
        IOException failure = null;
        for (S3ReplayStorage current : backends) {
            try {
                current.close();
            } catch (RuntimeException exception) {
                if (failure == null) {
                    failure = new IOException("S3 client close failed", exception);
                } else {
                    failure.addSuppressed(exception);
                }
            }
        }
        backends.clear();
        server.stop();
        if (failure != null) {
            throw failure;
        }
    }
}
