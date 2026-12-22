package dev.voldechse.replayframework.storage.sftp;

import dev.voldechse.replayframework.api.document.Field;
import dev.voldechse.replayframework.api.document.codec.Codecs;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.document.schema.Schema;
import dev.voldechse.replayframework.storage.ReplayStorage;
import dev.voldechse.replayframework.storage.provider.SettingCodecs;
import dev.voldechse.replayframework.storage.provider.StorageProvider;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;

/** Opens paths on verified SFTP servers. Secrets stay in the environment. */
public final class SftpStorageProvider implements StorageProvider {

    private static final Field<String> HOST = Codecs.STRING.field("host");
    private static final Field<Integer> PORT = Codecs.INT.field("port").withDefault(22);
    private static final Field<String> USERNAME = Codecs.STRING.field("username");
    private static final Field<String> BASE_PATH = Codecs.STRING.field("basePath");
    private static final Field<Path> KNOWN_HOSTS_FILE = SettingCodecs.RELATIVE_PATH.field("knownHostsFile");
    private static final Field<SftpStorageConfiguration.AuthenticationMethod> AUTHENTICATION =
            Codecs.enumOf(SftpStorageConfiguration.AuthenticationMethod.class).field("authentication")
                    .withDefault(SftpStorageConfiguration.AuthenticationMethod.SSH_AGENT);
    private static final Field<Optional<Path>> PRIVATE_KEY_FILE =
            SettingCodecs.OPTIONAL_RELATIVE_PATH.field("privateKeyFile").withDefault(Optional.empty());
    private static final Field<Optional<String>> PASSWORD_ENV =
            SettingCodecs.ENVIRONMENT_NAME.field("passwordEnv").withDefault(Optional.empty());
    private static final Field<Optional<String>> PASSPHRASE_ENV =
            SettingCodecs.ENVIRONMENT_NAME.field("privateKeyPassphraseEnv").withDefault(Optional.empty());
    private static final Field<Integer> POOL_SIZE = Codecs.INT.field("poolSize").withDefault(4);
    private static final Field<Duration> ACQUIRE_TIMEOUT =
            SettingCodecs.POSITIVE_DURATION.field("acquireTimeout").withDefault(Duration.ofSeconds(5));
    private static final Field<Duration> CONNECT_TIMEOUT =
            SettingCodecs.POSITIVE_DURATION.field("connectTimeout").withDefault(Duration.ofSeconds(10));
    private static final Field<Duration> OPERATION_TIMEOUT =
            SettingCodecs.POSITIVE_DURATION.field("operationTimeout").withDefault(Duration.ofSeconds(30));
    private static final Field<Duration> CLOSE_TIMEOUT =
            SettingCodecs.POSITIVE_DURATION.field("closeTimeout").withDefault(Duration.ofSeconds(10));
    private static final Field<Integer> MAX_ATTEMPTS = Codecs.INT.field("maxAttempts").withDefault(3);
    private static final Field<Duration> BASE_BACKOFF =
            SettingCodecs.POSITIVE_DURATION.field("baseBackoff").withDefault(Duration.ofMillis(100));
    private static final Field<Duration> MAX_BACKOFF =
            SettingCodecs.POSITIVE_DURATION.field("maxBackoff").withDefault(Duration.ofSeconds(2));

    private static final Schema SETTINGS = Schema.builder().strict().fields(List.of(
            HOST, PORT, USERNAME, BASE_PATH, KNOWN_HOSTS_FILE, AUTHENTICATION, PRIVATE_KEY_FILE,
            PASSWORD_ENV, PASSPHRASE_ENV, POOL_SIZE, ACQUIRE_TIMEOUT, CONNECT_TIMEOUT,
            OPERATION_TIMEOUT, CLOSE_TIMEOUT, MAX_ATTEMPTS, BASE_BACKOFF, MAX_BACKOFF)).build();

    @Override
    public String type() {
        return "sftp";
    }

    @Override
    public Schema settings() {
        return SETTINGS;
    }

    @Override
    public ReplayStorage open(Document settings, Path dataDirectory) {
        return new SftpReplayStorage(configuration(settings, dataDirectory));
    }

    static SftpStorageConfiguration configuration(Document settings, Path dataDirectory) {
        SftpStorageConfiguration.Builder builder = SftpStorageConfiguration.builder()
                .host(settings.require(HOST))
                .port(settings.require(PORT))
                .username(settings.require(USERNAME))
                .basePath(settings.require(BASE_PATH))
                .knownHostsFile(dataDirectory.resolve(settings.require(KNOWN_HOSTS_FILE)).normalize())
                .poolSize(settings.require(POOL_SIZE))
                .acquireTimeout(settings.require(ACQUIRE_TIMEOUT))
                .connectTimeout(settings.require(CONNECT_TIMEOUT))
                .operationTimeout(settings.require(OPERATION_TIMEOUT))
                .closeTimeout(settings.require(CLOSE_TIMEOUT))
                .maxAttempts(settings.require(MAX_ATTEMPTS))
                .baseBackoff(settings.require(BASE_BACKOFF))
                .maxBackoff(settings.require(MAX_BACKOFF));
        switch (settings.require(AUTHENTICATION)) {
            case PASSWORD -> builder.password(secret(settings.require(PASSWORD_ENV)
                    .orElseThrow(() -> new IllegalArgumentException("passwordEnv is required for PASSWORD"))));
            case PRIVATE_KEY -> {
                Path key = dataDirectory.resolve(settings.require(PRIVATE_KEY_FILE)
                        .orElseThrow(() -> new IllegalArgumentException(
                                "privateKeyFile is required for PRIVATE_KEY"))).normalize();
                builder.privateKey(key, settings.require(PASSPHRASE_ENV)
                        .map(SftpStorageProvider::secret).orElse(null));
            }
            case SSH_AGENT -> builder.sshAgent();
        }
        return builder.build();
    }

    private static SftpStorageConfiguration.SecretSource secret(String environmentName) {
        String value = System.getenv(environmentName);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("environment variable " + environmentName + " is missing");
        }
        return value::toCharArray;
    }
}
