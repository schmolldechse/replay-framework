package dev.voldechse.replayframework.storage.provider;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Where a secret of {@code config.json} is kept. The configuration names the
 * place and never the secret itself, so it can be shown, shared and backed up
 * without giving anything away. The secret is read where it is needed.
 */
public sealed interface Secret {

    /**
     * Reads the secret.
     *
     * @param dataDirectory the plugin data directory, where the paths of files start
     * @return the secret, never blank
     * @throws IllegalArgumentException when there is none at the place
     */
    String read(Path dataDirectory);

    /**
     * An environment variable of the server.
     *
     * @param name the name of the variable
     */
    record Environment(String name) implements Secret {

        /** Requires a name a variable can have. */
        public Environment {
            if (!name.matches("[A-Za-z_][A-Za-z0-9_]*")) {
                throw new IllegalArgumentException("must be a valid environment name");
            }
        }

        @Override
        public String read(Path dataDirectory) {
            String value = System.getenv(name);
            if (value == null || value.isBlank()) {
                throw new IllegalArgumentException("environment variable " + name + " is not set");
            }
            return value;
        }
    }

    /**
     * The content of a file, without the line break editors and {@code echo} end it with.
     *
     * @param path the file, below the plugin data directory
     */
    record InFile(Path path) implements Secret {

        /** Requires the path. */
        public InFile {
            Objects.requireNonNull(path, "path");
        }

        @Override
        public String read(Path dataDirectory) {
            String content;
            try {
                content = Files.readString(dataDirectory.resolve(path));
            } catch (NoSuchFileException absent) {
                throw new IllegalArgumentException(
                        "file " + portablePath() + " does not exist in the plugin directory", absent);
            } catch (IOException unreadable) {
                throw new IllegalArgumentException("file " + portablePath() + " cannot be read", unreadable);
            }
            String secret = content.replaceFirst("\\R\\z", "");
            if (secret.isBlank()) {
                throw new IllegalArgumentException("file " + portablePath() + " is empty");
            }
            return secret;
        }

        /** The path as every system reads it. */
        String portablePath() {
            return path.toString().replace(File.separatorChar, '/');
        }
    }
}
