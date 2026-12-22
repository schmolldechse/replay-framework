package dev.voldechse.replayframework.core.recording.publication;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.api.id.ReplayId;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RecordingWorkspacesTest {

    @Test
    void createsListsAndDeletesOneWorkspace(@TempDir Path temporaryDirectory) {
        RecordingWorkspaces workspaces = new RecordingWorkspaces(temporaryDirectory);
        ReplayId id = ReplayId.random();

        Path workspace = workspaces.create(id);

        assertTrue(Files.isDirectory(workspace));
        assertEquals(List.of(id), workspaces.list());
        workspaces.delete(id);
        assertFalse(Files.exists(workspace));
        assertEquals(List.of(), workspaces.list());
    }

    @Test
    void deleteOfAMissingWorkspaceIsANoOp(@TempDir Path temporaryDirectory) {
        RecordingWorkspaces workspaces = new RecordingWorkspaces(temporaryDirectory);

        workspaces.delete(ReplayId.random());
    }

    @Test
    void rejectsTheStagingRootAndPathsOutsideIt(@TempDir Path temporaryDirectory) throws IOException {
        RecordingWorkspaces workspaces = new RecordingWorkspaces(temporaryDirectory);
        Path outside = Files.createDirectories(temporaryDirectory.resolve("outside"));
        Path stagingRoot = Files.createDirectories(temporaryDirectory.resolve("recordings"));
        Path nested = Files.createDirectories(stagingRoot.resolve("nested").resolve("deeper"));

        assertThrows(SecurityException.class, () -> workspaces.delete(outside));
        assertThrows(SecurityException.class, () -> workspaces.delete(stagingRoot));
        assertThrows(SecurityException.class, () -> workspaces.delete(nested));
    }

    @Test
    void listsOnlyReplayDirectories(@TempDir Path temporaryDirectory) throws IOException {
        RecordingWorkspaces workspaces = new RecordingWorkspaces(temporaryDirectory);
        ReplayId id = ReplayId.random();
        workspaces.create(id);
        Path stagingRoot = temporaryDirectory.resolve("recordings");
        Files.createDirectories(stagingRoot.resolve("not-a-replay"));
        Files.writeString(stagingRoot.resolve("also-not-a-replay"), "file");

        assertEquals(List.of(id), workspaces.list());
    }

    @Test
    void reportsLastModifiedAndMissingWorkspaces(@TempDir Path temporaryDirectory) throws IOException {
        RecordingWorkspaces workspaces = new RecordingWorkspaces(temporaryDirectory);
        ReplayId id = ReplayId.random();
        Path workspace = workspaces.create(id);
        Instant modified = Instant.parse("2026-08-25T10:00:00Z");
        Files.setLastModifiedTime(workspace, FileTime.from(modified));

        assertEquals(Optional.of(modified), workspaces.lastModified(id));

        workspaces.delete(id);
        assertEquals(Optional.empty(), workspaces.lastModified(id));
    }

    @Test
    void createRejectsAFileAtTheWorkspacePath(@TempDir Path temporaryDirectory) throws IOException {
        RecordingWorkspaces workspaces = new RecordingWorkspaces(temporaryDirectory);
        ReplayId id = ReplayId.random();
        Path stagingRoot = Files.createDirectories(temporaryDirectory.resolve("recordings"));
        Files.writeString(stagingRoot.resolve(id.toString()), "not a directory");

        assertThrows(SecurityException.class, () -> workspaces.create(id));
    }
}
