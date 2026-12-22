package dev.voldechse.replayframework.adapter.paper.packet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Compares the packet classes of every version module with those of the
 * version before it.
 *
 * <p>Every adapter defines its packets itself, so a packet that did not change
 * has the same class in each of them, and a fix must reach all. A class that
 * differs is listed in the newer module's {@code packet-differences.txt} with
 * a reason and the fingerprints of both files, so a later change to one of
 * them is noticed too.</p>
 */
final class PacketDriftTest {

    private static final String DIFFERENCES = "packet-differences.txt";
    private static final String DEFINITIONS =
            "src/main/java/dev/voldechse/replayframework/adapter/paper/nms/packet/clientbound/definition";
    private static final Pattern MODULE = Pattern.compile("paper-(\\d+)_(\\d+)");

    @Test
    void packetClassesDifferOnlyWhereTheNewerVersionSaysSo() throws IOException {
        List<Path> modules = modules(Path.of(System.getProperty("replay.projectDir"), "replay-adapter"));
        assertFalse(modules.size() < 2, "version modules found: " + modules);
        List<String> failures = new ArrayList<>();
        for (int index = 1; index < modules.size(); index++) {
            Path newer = modules.get(index);
            compare(classes(modules.get(index - 1)), classes(newer), differences(newer.resolve(DIFFERENCES)))
                    .forEach(failure -> failures.add(newer.getFileName() + ": " + failure));
        }
        assertEquals("", String.join("\n", failures));
    }

    @Test
    void versionsAreOrderedByNumber() throws IOException {
        assertEquals(List.of("paper-26_2", "paper-26_10", "paper-27_1"),
                Stream.of("paper-27_1", "paper-26_10", "paper-26_2", "paper-common", "paper-nms")
                        .filter(name -> MODULE.matcher(name).matches())
                        .sorted(Comparator.comparingInt(PacketDriftTest::order))
                        .toList());
    }

    @Test
    void reportsAChangeThatIsNotListed() {
        assertEquals(List.of("Foo.java differs from the version before; fix both or list it: changed | Foo.java | "
                        + sha256("older") + " | " + sha256("newer") + " | <reason>"),
                compare(Map.of("Foo.java", "older"), Map.of("Foo.java", "newer"), Map.of()));
    }

    @Test
    void acceptsAListedChangeUntilOneOfTheFilesChanges() {
        Map<String, Difference> listed = Map.of(
                "Foo.java", new Difference("changed", sha256("older"), sha256("newer")));

        assertEquals(List.of(), compare(Map.of("Foo.java", "older"), Map.of("Foo.java", "newer"), listed));
        assertEquals(1, compare(Map.of("Foo.java", "fixed"), Map.of("Foo.java", "newer"), listed).size());
        assertEquals(1, compare(Map.of("Foo.java", "older"), Map.of("Foo.java", "fixed"), listed).size());
    }

    @Test
    void newAndRemovedPacketsAreListedToo() {
        Map<String, String> none = Map.of();
        Map<String, String> one = Map.of("Foo.java", "text");

        assertEquals(1, compare(none, one, Map.of()).size());
        assertEquals(1, compare(one, none, Map.of()).size());
        assertEquals(List.of(), compare(none, one, Map.of("Foo.java", new Difference("new", "-", sha256("text")))));
        assertEquals(List.of(), compare(one, none, Map.of("Foo.java", new Difference("removed", sha256("text"), "-"))));
    }

    @Test
    void reportsAnEntryThatNoLongerDiffers() {
        assertEquals(List.of("Foo.java no longer differs; remove its entry"),
                compare(Map.of("Foo.java", "same"), Map.of("Foo.java", "same"),
                        Map.of("Foo.java", new Difference("changed", sha256("same"), sha256("other")))));
    }

    private static List<String> compare(
            Map<String, String> older, Map<String, String> newer, Map<String, Difference> listed) {
        List<String> failures = new ArrayList<>();
        TreeSet<String> paths = new TreeSet<>(older.keySet());
        paths.addAll(newer.keySet());
        paths.addAll(listed.keySet());
        for (String path : paths) {
            Difference actual = Difference.between(older.get(path), newer.get(path));
            Difference expected = listed.get(path);
            if (actual == null) {
                if (expected != null) {
                    failures.add(path + " no longer differs; remove its entry");
                }
            } else if (!actual.equals(expected)) {
                failures.add(path + " differs from the version before; fix both or list it: "
                        + actual.kind() + " | " + path + " | " + actual.older() + " | " + actual.newer() + " | <reason>");
            }
        }
        return failures;
    }

    private static List<Path> modules(Path adapters) throws IOException {
        try (Stream<Path> directories = Files.list(adapters)) {
            return directories
                    .filter(directory -> MODULE.matcher(directory.getFileName().toString()).matches())
                    .sorted(Comparator.comparingInt(directory -> order(directory.getFileName().toString())))
                    .toList();
        }
    }

    private static int order(String module) {
        Matcher version = MODULE.matcher(module);
        if (!version.matches()) {
            throw new IllegalArgumentException(module);
        }
        return Integer.parseInt(version.group(1)) * 1000 + Integer.parseInt(version.group(2));
    }

    /** The packet classes of a module by domain and name. The tables next to them are the version's own. */
    private static Map<String, String> classes(Path module) throws IOException {
        Path root = module.resolve(DEFINITIONS);
        Map<String, String> classes = new TreeMap<>();
        try (Stream<Path> files = Files.walk(root)) {
            for (Path file : files.filter(path -> path.toString().endsWith("PacketDefinition.java")).toList()) {
                classes.put(root.relativize(file).toString().replace('\\', '/'),
                        Files.readString(file).replace("\r\n", "\n"));
            }
        }
        return classes;
    }

    private static Map<String, Difference> differences(Path file) throws IOException {
        Map<String, Difference> differences = new TreeMap<>();
        for (String line : Files.readAllLines(file)) {
            if (line.isBlank() || line.startsWith("#")) {
                continue;
            }
            String[] parts = line.split("\\s*\\|\\s*", 5);
            if (parts.length != 5 || parts[4].isBlank()) {
                throw new IOException("an entry needs kind, class, both fingerprints and a reason: " + line);
            }
            if (differences.put(parts[1], new Difference(parts[0], parts[2], parts[3])) != null) {
                throw new IOException("listed twice: " + parts[1]);
            }
        }
        return differences;
    }

    private static String sha256(String content) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(content.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException("SHA-256 is not available", failure);
        }
    }

    private record Difference(String kind, String older, String newer) {
        /** {@code null} when both versions have the same class. */
        private static Difference between(String older, String newer) {
            if (older == null && newer == null || older != null && older.equals(newer)) {
                return null;
            }
            return new Difference(
                    older == null ? "new" : newer == null ? "removed" : "changed",
                    older == null ? "-" : sha256(older),
                    newer == null ? "-" : sha256(newer));
        }
    }
}
