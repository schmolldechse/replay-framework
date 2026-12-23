package dev.voldechse.replayframework.format.golden;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * Replays that real servers recorded. They say what the format is: whatever
 * changes, these files are still read, with the same content.
 *
 * <p>Each lies in {@code golden/<name>} with its files in {@code replay} and
 * what an adapter reads from it in {@code content.txt}. Until the first release
 * a change of the format replaces them. From then on they are never touched,
 * and a new version of the format or of an adapter's payload adds one.</p>
 */
public final class GoldenReplays {

    private GoldenReplays() {
    }

    /**
     * One golden replay.
     *
     * @param name the name of its directory
     * @param files the directory of the replay
     * @param content what an adapter reads from it
     */
    public record GoldenReplay(String name, Path files, String content) {
    }

    /** Copies the golden replays into a directory. */
    public static List<GoldenReplay> copyTo(Path directory) throws IOException {
        URL resource = Objects.requireNonNull(GoldenReplays.class.getResource("/golden"), "golden replays");
        URI location;
        try {
            location = resource.toURI();
        } catch (URISyntaxException exception) {
            throw new IOException(exception);
        }
        if (!location.getScheme().equals("jar")) {
            return copy(Path.of(location), directory);
        }
        try (FileSystem jar = FileSystems.newFileSystem(location, Map.of())) {
            return copy(jar.getPath("/golden"), directory);
        }
    }

    private static List<GoldenReplay> copy(Path source, Path directory) throws IOException {
        List<Path> files;
        try (Stream<Path> all = Files.walk(source)) {
            files = all.filter(Files::isRegularFile).toList();
        }
        for (Path file : files) {
            Path target = directory.resolve(source.relativize(file).toString());
            Files.createDirectories(target.getParent());
            Files.copy(file, target);
        }
        List<GoldenReplay> replays = new ArrayList<>();
        try (Stream<Path> names = Files.list(directory)) {
            for (Path replay : names.sorted().toList()) {
                replays.add(new GoldenReplay(replay.getFileName().toString(), replay.resolve("replay"),
                        Files.readString(replay.resolve("content.txt"))));
            }
        }
        return replays;
    }
}
