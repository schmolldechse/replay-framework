package dev.voldechse.replayframework.adapter.paper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Compares the production sources of the two Paper version modules.
 *
 * <p>The adapters intentionally implement their packets themselves. This test
 * only makes accidental drift visible: after normalizing version names, class
 * prefixes, packet IDs and version strings, every remaining difference must be
 * listed in {@code replay-adapter/adapter-drift-allowlist.txt} with a reason
 * and a fingerprint. A changed fingerprint or a stale entry fails the build.</p>
 */
final class AdapterDriftTest {

    private static final String ALLOWLIST = "replay-adapter/adapter-drift-allowlist.txt";
    private static final String OLDER_SOURCES = "replay-adapter/paper-26_2/src/main";
    private static final String NEWER_SOURCES = "replay-adapter/paper-26_3/src/main";
    private static final Path PROJECT_ROOT = projectRoot();

    @Test
    void productionSourcesDifferOnlyInTheReviewedAllowlist() throws IOException {
        Map<String, String> older = readTree(PROJECT_ROOT.resolve(OLDER_SOURCES));
        Map<String, String> newer = readTree(PROJECT_ROOT.resolve(NEWER_SOURCES));
        Map<String, Entry> allowlist = readAllowlist(PROJECT_ROOT.resolve(ALLOWLIST));

        List<String> failures = compare(older, newer, allowlist);

        assertTrue(failures.isEmpty(), () -> "adapter drift check failed:\n"
                + String.join("\n", failures));
    }

    @Test
    void normalizationIgnoresVersionSpecificNamesAndPacketIds() {
        String older = """
                package dev.example.v26_2;
                final class Paper26_2Foo {
                    static final int PACKET_ID = 0x17;
                    String version = "26.2";
                    Class<?> type = Id023Bar.class;
                }
                """;
        String newer = """
                package dev.example.v26_3;
                final class Paper26_3Foo {
                    static final int PACKET_ID = 0x18;
                    String version = "26.3";
                    Class<?> type = Id024Bar.class;
                }
                """;

        assertEquals(normalizeContent(older), normalizeContent(newer));
    }

    @Test
    void reportsAnUnlistedDifference() {
        Map<String, String> older = Map.of("java/Foo.java", "older");
        Map<String, String> newer = Map.of("java/Foo.java", "newer");

        List<String> failures = compare(older, newer, Map.of());

        assertTrue(failures.stream().anyMatch(
                failure -> failure.contains("unlisted difference: java/Foo.java")));
    }

    @Test
    void acceptsAFingerprintedDifference() {
        Map<String, String> older = Map.of("java/Foo.java", "older");
        Map<String, String> newer = Map.of("java/Foo.java", "newer");
        Entry entry = new Entry(
                Kind.API_CHANGE, "java/Foo.java", sha256("older"), sha256("newer"), "reviewed");

        assertTrue(compare(older, newer, Map.of("java/Foo.java", entry)).isEmpty());
    }

    @Test
    void reportsAChangedFingerprint() {
        Map<String, String> older = Map.of("java/Foo.java", "older");
        Map<String, String> newer = Map.of("java/Foo.java", "newer");
        Entry entry = new Entry(
                Kind.API_CHANGE, "java/Foo.java", sha256("older"), sha256("stale"), "reviewed");

        List<String> failures = compare(older, newer, Map.of("java/Foo.java", entry));

        assertTrue(failures.stream().anyMatch(
                failure -> failure.contains("allowlisted difference changed: java/Foo.java")));
    }

    @Test
    void reportsAStaleAllowlistEntry() {
        Map<String, String> older = Map.of("java/Foo.java", "same");
        Map<String, String> newer = Map.of("java/Foo.java", "same");
        Entry entry = new Entry(
                Kind.API_CHANGE, "java/Foo.java", sha256("same"), sha256("same"), "reviewed");

        List<String> failures = compare(older, newer, Map.of("java/Foo.java", entry));

        assertTrue(failures.stream().anyMatch(
                failure -> failure.contains("stale allowlist entry")));
    }

    @Test
    void requiresAnAllowlistEntryForANewFile() {
        Map<String, String> older = Map.of();
        Map<String, String> newer = Map.of("java/New.java", "new");

        List<String> failures = compare(older, newer, Map.of());

        assertTrue(failures.stream().anyMatch(
                failure -> failure.contains("file exists only in 26.3: java/New.java")));
    }

    private static Path projectRoot() {
        String configured = System.getProperty("replay.projectDir");
        if (configured != null && !configured.isBlank()) {
            return Path.of(configured).toAbsolutePath().normalize();
        }
        Path candidate = Path.of("").toAbsolutePath().normalize();
        while (candidate != null) {
            if (Files.isRegularFile(candidate.resolve("settings.gradle.kts"))) {
                return candidate;
            }
            candidate = candidate.getParent();
        }
        throw new IllegalStateException(
                "cannot locate the project root; run the test through Gradle or set -Dreplay.projectDir");
    }

    private static Map<String, String> readTree(Path root) throws IOException {
        if (!Files.isDirectory(root)) {
            throw new IOException("adapter source tree is missing: " + root);
        }
        Map<String, String> files = new TreeMap<>();
        try (Stream<Path> paths = Files.walk(root)) {
            for (Path path : paths.filter(Files::isRegularFile).toList()) {
                String relative = normalizePath(root.relativize(path).toString());
                String content = normalizeContent(Files.readString(path));
                String previous = files.putIfAbsent(relative, content);
                if (previous != null) {
                    throw new IOException("normalized path collision: " + relative);
                }
            }
        }
        return files;
    }

    private static Map<String, Entry> readAllowlist(Path file) throws IOException {
        if (!Files.isRegularFile(file)) {
            throw new IOException("adapter drift allowlist is missing: " + file);
        }
        Map<String, Entry> entries = new TreeMap<>();
        List<String> lines = Files.readAllLines(file);
        for (int index = 0; index < lines.size(); index++) {
            String line = lines.get(index);
            int lineNumber = index + 1;
            String trimmed = line.strip();
            if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                continue;
            }
            String[] parts = trimmed.split("\\s*\\|\\s*", 5);
            if (parts.length != 5) {
                throw new IOException("invalid allowlist line " + lineNumber + ": " + line);
            }
            Kind kind = parseKind(parts[0], lineNumber);
            String path = normalizePath(parts[1]);
            if (!path.equals(parts[1])) {
                throw new IOException("allowlist path is not normalized at line " + lineNumber + ": " + parts[1]);
            }
            String olderHash = parts[2];
            String newerHash = parts[3];
            String reason = parts[4];
            if (reason.isBlank()) {
                throw new IOException("allowlist reason is empty at line " + lineNumber + ": " + line);
            }
            if (kind == Kind.API_CHANGE) {
                requireHash(olderHash, lineNumber);
                requireHash(newerHash, lineNumber);
            } else if (!"-".equals(olderHash) || !"-".equals(newerHash)) {
                throw new IOException("only api-change entries carry hashes at line " + lineNumber + ": " + line);
            }
            Entry entry = new Entry(kind, path, olderHash, newerHash, reason);
            if (entries.putIfAbsent(path, entry) != null) {
                throw new IOException("duplicate allowlist entry at line " + lineNumber + ": " + path);
            }
        }
        return entries;
    }

    private static Kind parseKind(String text, int lineNumber) throws IOException {
        return switch (text.strip()) {
            case "api-change" -> Kind.API_CHANGE;
            case "new-in-26.2" -> Kind.NEW_IN_26_2;
            case "new-in-26.3" -> Kind.NEW_IN_26_3;
            default -> throw new IOException("unknown allowlist kind at line " + lineNumber + ": " + text);
        };
    }

    private static void requireHash(String hash, int lineNumber) throws IOException {
        if (!hash.matches("[0-9a-f]{64}")) {
            throw new IOException("invalid SHA-256 at line " + lineNumber + ": " + hash);
        }
    }

    private static List<String> compare(
            Map<String, String> older, Map<String, String> newer, Map<String, Entry> allowlist) {
        List<String> failures = new ArrayList<>();
        TreeSet<String> all = new TreeSet<>(older.keySet());
        all.addAll(newer.keySet());

        for (String path : all) {
            boolean inOlder = older.containsKey(path);
            boolean inNewer = newer.containsKey(path);
            Entry entry = allowlist.get(path);

            if (inOlder && inNewer) {
                String olderHash = sha256(older.get(path));
                String newerHash = sha256(newer.get(path));
                if (olderHash.equals(newerHash)) {
                    if (entry != null) {
                        failures.add("stale allowlist entry (files are identical): " + path);
                    }
                    continue;
                }
                if (entry == null) {
                    failures.add("unlisted difference: " + path
                            + " (add it to " + ALLOWLIST + " with a reason)");
                } else if (entry.kind() != Kind.API_CHANGE) {
                    failures.add("allowlist entry expects a file in only one adapter, but it exists in both: " + path);
                } else if (!entry.olderHash().equals(olderHash) || !entry.newerHash().equals(newerHash)) {
                    failures.add("allowlisted difference changed: " + path
                            + " (allowed: " + entry.reason()
                            + "; expected " + entry.olderHash() + " / " + entry.newerHash()
                            + ", actual " + olderHash + " / " + newerHash
                            + "; review the diff and update " + ALLOWLIST + ")");
                }
            } else if (inOlder) {
                if (entry == null) {
                    failures.add("file exists only in 26.2: " + path
                            + " (add a new-in-26.2 entry to " + ALLOWLIST + ")");
                } else if (entry.kind() != Kind.NEW_IN_26_2) {
                    failures.add("allowlist entry does not expect a 26.2-only file: " + path);
                }
            } else {
                if (entry == null) {
                    failures.add("file exists only in 26.3: " + path
                            + " (add a new-in-26.3 entry to " + ALLOWLIST + ")");
                } else if (entry.kind() != Kind.NEW_IN_26_3) {
                    failures.add("allowlist entry does not expect a 26.3-only file: " + path);
                }
            }
        }

        for (Entry entry : allowlist.values()) {
            if (!all.contains(entry.path())) {
                failures.add("allowlisted file does not exist: " + entry.path());
            }
        }
        return failures;
    }

    private static String normalizePath(String path) {
        String normalized = path.replace('\\', '/');
        normalized = normalized.replaceAll("v26_[23]", "vX");
        normalized = normalized.replaceAll("Paper26_[23]", "PaperX");
        normalized = normalized.replaceAll("Id\\d{3}", "IdN");
        return normalized;
    }

    private static String normalizeContent(String content) {
        String normalized = content.replace("\r\n", "\n").replace('\r', '\n');
        normalized = normalized.replaceAll("v26_[23]", "vX");
        normalized = normalized.replaceAll("Paper26_[23]", "PaperX");
        normalized = normalized.replaceAll("Id\\d{3}", "IdN");
        normalized = normalized.replaceAll("26\\.[23]", "X");
        normalized = normalized.replaceAll("PACKET_ID\\s*=\\s*0x[0-9a-fA-F]+", "PACKET_ID = 0xN");
        normalized = normalized.replaceAll("\\b0x[0-9a-fA-F]{2}\\b", "0xNN");
        return normalized.lines()
                .map(String::stripTrailing)
                .collect(Collectors.joining("\n"));
    }

    private static String sha256(String content) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(content.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException("SHA-256 is not available", failure);
        }
    }

    private enum Kind {
        API_CHANGE,
        NEW_IN_26_2,
        NEW_IN_26_3
    }

    private record Entry(
            Kind kind, String path, String olderHash, String newerHash, String reason) {}
}
