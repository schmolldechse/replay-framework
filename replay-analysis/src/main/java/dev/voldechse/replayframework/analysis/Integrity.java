package dev.voldechse.replayframework.analysis;

import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

/** Sizes and digests of the listed files, and files the manifest does not list. */
final class Integrity {

    private Integrity() {
    }

    static void checkFiles(ReplayDirectory replay, ReplayAnalyzer.Findings findings) throws IOException {
        for (ReplayManifest.ArtifactFile file : replay.manifest().files()) {
            check(replay, file, findings);
        }
        Set<String> listed = new HashSet<>();
        replay.manifest().files().forEach(file -> listed.add(file.path()));
        listed.add("manifest.json");
        List<String> unlisted;
        try (Stream<Path> paths = Files.walk(replay.root())) {
            unlisted = paths.filter(Files::isRegularFile)
                    .map(path -> replay.root().relativize(path).toString().replace('\\', '/'))
                    .filter(path -> !listed.contains(path))
                    .sorted()
                    .toList();
        }
        unlisted.forEach(path -> findings.warning(path, "is not listed in the manifest"));
    }

    private static void check(ReplayDirectory replay, ReplayManifest.ArtifactFile file, ReplayAnalyzer.Findings findings) {
        Path path = replay.path(file);
        try {
            if (!Files.isRegularFile(path)) {
                findings.error(file.path(), "is listed but missing");
                return;
            }
            long size = Files.size(path);
            if (size != file.sizeBytes()) {
                findings.error(file.path(), "has " + size + " bytes, the manifest lists " + file.sizeBytes());
                return;
            }
            String digest = sha256(path);
            if (!digest.equals(file.sha256())) {
                findings.error(file.path(), "has SHA-256 " + digest + ", the manifest lists " + file.sha256());
            }
        } catch (IOException exception) {
            findings.error(file.path(), "cannot be read: " + exception.getMessage());
        }
    }

    private static String sha256(Path path) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("every Java runtime has SHA-256", exception);
        }
        try (InputStream input = Files.newInputStream(path)) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = input.read(buffer)) >= 0) {
                digest.update(buffer, 0, read);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }
}
