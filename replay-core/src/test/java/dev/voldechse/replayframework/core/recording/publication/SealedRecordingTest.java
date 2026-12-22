package dev.voldechse.replayframework.core.recording.publication;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class SealedRecordingTest {

    @Test
    void aWorkspaceWithoutTheCommitMarkerIsNotSealed(@TempDir Path workspace) throws IOException {
        assertFalse(SealedRecording.exists(workspace));
        Files.writeString(workspace.resolve(SealedRecording.TRACKS_FILE), "{}");
        assertFalse(SealedRecording.exists(workspace), "tracks.json alone is a half-written seal");
        Files.writeString(workspace.resolve(SealedRecording.SEAL_FILE), "{}");
        assertTrue(SealedRecording.exists(workspace));
    }
}
