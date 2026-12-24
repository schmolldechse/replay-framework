package dev.voldechse.replayframework.storage.s3;

import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.storage.provider.StorageProvider;
import java.net.ConnectException;
import java.net.URI;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.ServiceLoader;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.exception.SdkClientException;
import software.amazon.awssdk.regions.Region;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

final class S3StorageProviderTest {

    private final StorageProvider provider = new S3StorageProvider();

    @Test
    void isFoundAsAService() {
        assertEquals(List.of("s3"), ServiceLoader.load(StorageProvider.class).stream()
                .map(found -> found.get().type()).toList());
    }

    @Test
    void needsABucketAndKnowsItsOwnSettingsOnly() {
        assertEquals(1, provider.settings().validate(Document.empty()).size());
        assertEquals(0, provider.settings().validate(Document.builder().put("bucket", "replays").build()).size());
        assertEquals(1, provider.settings().validate(
                Document.builder().put("bucket", "replays").put("host", "example.net").build()).size());
        assertEquals(1, provider.settings().validate(
                Document.builder().put("bucket", "replays").put("credentialProvider", "STATIC").build()).size());
    }

    @Test
    void readsEverySetting() {
        S3StorageConfiguration configuration = S3StorageProvider.configuration(Document.builder()
                .put("bucket", "replays")
                .put("prefix", "/production/")
                .put("region", "us-east-1")
                .put("endpointOverride", "http://127.0.0.1:9000")
                .put("pathStyleAccessEnabled", true)
                .put("credentialProvider", "PROFILE")
                .put("profileName", "archive")
                .put("maxAttempts", 5)
                .put("baseBackoff", "PT0.2S")
                .put("maxBackoff", "PT4S")
                .build());

        assertEquals("replays", configuration.bucket());
        assertEquals("production", configuration.prefix());
        assertEquals(Region.US_EAST_1, configuration.region());
        assertEquals(Optional.of(URI.create("http://127.0.0.1:9000")), configuration.endpointOverride());
        assertEquals(true, configuration.pathStyleAccessEnabled());
        assertEquals(S3StorageConfiguration.CredentialProviderSelection.PROFILE,
                configuration.credentialProviderSelection());
        assertEquals(Optional.of("archive"), configuration.profileName());
        assertEquals(5, configuration.maxAttempts());
        assertEquals(Duration.ofMillis(200), configuration.baseBackoff());
        assertEquals(Duration.ofSeconds(4), configuration.maxBackoff());
    }

    /** The test runs without Netty, as the plugin does: Paper's lacks parts the SDK's Netty client needs. */
    @Test
    void reachesTheNetworkWithoutNetty() {
        assertThrows(ClassNotFoundException.class, () -> Class.forName("io.netty.channel.Channel"));
        S3StorageConfiguration configuration = S3StorageProvider.configuration(Document.builder()
                .put("bucket", "replays")
                .put("endpointOverride", "http://127.0.0.1:1")
                .put("maxAttempts", 1)
                .build());
        S3ReplayStorage storage = new S3ReplayStorage(S3StorageProvider.client(configuration,
                StaticCredentialsProvider.create(AwsBasicCredentials.create("access", "secret"))), configuration);

        SdkClientException failure = assertThrows(SdkClientException.class, storage::identity);

        assertInstanceOf(ConnectException.class, failure.getCause());
        storage.close();
    }

    @Test
    void refusesValuesThatDoNotFitTogether() {
        Document settings = Document.builder().put("bucket", "replays").put("credentialProvider", "PROFILE").build();
        assertThrows(IllegalArgumentException.class, () -> S3StorageProvider.configuration(settings));
    }
}
