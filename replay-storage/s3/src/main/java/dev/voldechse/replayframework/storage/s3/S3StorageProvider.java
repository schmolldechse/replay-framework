package dev.voldechse.replayframework.storage.s3;

import dev.voldechse.replayframework.api.document.Field;
import dev.voldechse.replayframework.api.document.codec.Codecs;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.document.schema.Schema;
import dev.voldechse.replayframework.storage.ReplayStorage;
import dev.voldechse.replayframework.storage.provider.SettingCodecs;
import dev.voldechse.replayframework.storage.provider.StorageProvider;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.ProfileCredentialsProvider;
import software.amazon.awssdk.core.client.config.ClientOverrideConfiguration;
import software.amazon.awssdk.core.retry.RetryPolicy;
import software.amazon.awssdk.core.retry.backoff.EqualJitterBackoffStrategy;
import software.amazon.awssdk.http.apache5.Apache5HttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3ClientBuilder;

/** Opens prefixes in S3-compatible buckets. */
public final class S3StorageProvider implements StorageProvider {

    private static final Field<String> BUCKET = Codecs.STRING.field("bucket");
    private static final Field<String> PREFIX = Codecs.STRING.field("prefix").withDefault("");
    private static final Field<String> REGION = Codecs.STRING.field("region").withDefault("eu-central-1");
    private static final Field<Optional<URI>> ENDPOINT_OVERRIDE =
            SettingCodecs.OPTIONAL_URI.field("endpointOverride").withDefault(Optional.empty());
    private static final Field<Boolean> PATH_STYLE_ACCESS =
            Codecs.BOOLEAN.field("pathStyleAccessEnabled").withDefault(false);
    private static final Field<S3StorageConfiguration.CredentialProviderSelection> CREDENTIAL_PROVIDER =
            Codecs.enumOf(S3StorageConfiguration.CredentialProviderSelection.class).field("credentialProvider")
                    .withDefault(S3StorageConfiguration.CredentialProviderSelection.DEFAULT_CHAIN);
    private static final Field<Optional<String>> PROFILE_NAME =
            SettingCodecs.OPTIONAL_TEXT.field("profileName").withDefault(Optional.empty());
    private static final Field<Integer> MAX_ATTEMPTS = Codecs.INT.field("maxAttempts").withDefault(3);
    private static final Field<Duration> BASE_BACKOFF =
            SettingCodecs.POSITIVE_DURATION.field("baseBackoff").withDefault(Duration.ofMillis(100));
    private static final Field<Duration> MAX_BACKOFF =
            SettingCodecs.POSITIVE_DURATION.field("maxBackoff").withDefault(Duration.ofSeconds(2));

    private static final Schema SETTINGS = Schema.builder().strict().fields(List.of(
            BUCKET, PREFIX, REGION, ENDPOINT_OVERRIDE, PATH_STYLE_ACCESS, CREDENTIAL_PROVIDER,
            PROFILE_NAME, MAX_ATTEMPTS, BASE_BACKOFF, MAX_BACKOFF)).build();

    @Override
    public String type() {
        return "s3";
    }

    @Override
    public Schema settings() {
        return SETTINGS;
    }

    @Override
    public ReplayStorage open(Document settings, Path dataDirectory) {
        S3StorageConfiguration configuration = configuration(settings);
        return new S3ReplayStorage(client(configuration, credentials(configuration)), configuration);
    }

    static S3StorageConfiguration configuration(Document settings) {
        S3StorageConfiguration.Builder builder = S3StorageConfiguration.builder()
                .bucket(settings.require(BUCKET))
                .prefix(settings.require(PREFIX))
                .region(Region.of(settings.require(REGION)))
                .pathStyleAccessEnabled(settings.require(PATH_STYLE_ACCESS))
                .credentialProviderSelection(settings.require(CREDENTIAL_PROVIDER))
                .maxAttempts(settings.require(MAX_ATTEMPTS))
                .baseBackoff(settings.require(BASE_BACKOFF))
                .maxBackoff(settings.require(MAX_BACKOFF));
        settings.require(ENDPOINT_OVERRIDE).ifPresent(builder::endpointOverride);
        settings.require(PROFILE_NAME).ifPresent(builder::profileName);
        return builder.build();
    }

    /** The client of a store. It brings its own HTTP client, for the Netty of the process belongs to Paper. */
    static S3Client client(S3StorageConfiguration configuration, AwsCredentialsProvider credentials) {
        EqualJitterBackoffStrategy backoff = EqualJitterBackoffStrategy.builder()
                .baseDelay(configuration.baseBackoff())
                .maxBackoffTime(configuration.maxBackoff())
                .build();
        RetryPolicy retryPolicy = RetryPolicy.builder()
                .numRetries(configuration.maxAttempts() - 1)
                .backoffStrategy(backoff)
                .throttlingBackoffStrategy(backoff)
                .build();
        S3ClientBuilder builder = S3Client.builder()
                .httpClientBuilder(Apache5HttpClient.builder())
                .region(configuration.region())
                .credentialsProvider(credentials)
                .forcePathStyle(configuration.pathStyleAccessEnabled())
                .overrideConfiguration(ClientOverrideConfiguration.builder().retryPolicy(retryPolicy).build());
        configuration.endpointOverride().ifPresent(builder::endpointOverride);
        return builder.build();
    }

    private static AwsCredentialsProvider credentials(S3StorageConfiguration configuration) {
        return switch (configuration.credentialProviderSelection()) {
            case DEFAULT_CHAIN -> DefaultCredentialsProvider.create();
            case PROFILE -> ProfileCredentialsProvider.create(configuration.profileName().orElseThrow());
        };
    }
}
