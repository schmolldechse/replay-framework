package dev.voldechse.replayframework.analysis;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.voldechse.replayframework.format.golden.GoldenReplays;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GoldenReplayTest {

    @Test
    void nothingIsWrongWithAGoldenReplay(@TempDir Path directory) throws IOException {
        for (GoldenReplays.GoldenReplay replay : GoldenReplays.copyTo(directory)) {
            ReplayReport report = new ReplayAnalyzer("test", ReplayAnalyzer.DEFAULT_BUCKET)
                    .analyze(ReplayDirectory.open(replay.files()));

            assertEquals(List.of(), report.verification().findings(), replay.name());
        }
    }
}
