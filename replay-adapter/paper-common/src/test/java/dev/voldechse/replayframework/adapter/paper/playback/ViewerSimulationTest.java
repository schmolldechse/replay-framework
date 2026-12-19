package dev.voldechse.replayframework.adapter.paper.playback;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class ViewerSimulationTest {

    @Test
    void aClientThatWasNeverToldStandsStill() {
        assertEquals(new ViewerSimulation.State(20.0F, true, 0.0D), new ViewerSimulation().state());
    }

    @Test
    void aRunningPlaybackAtOrAboveNormalSpeedRunsTheClientAtTheMultipleOfItsSpeed() {
        ViewerSimulation simulation = new ViewerSimulation();
        float[] rates = {20.0F, 40.0F, 80.0F};
        double[] speeds = {1.0D, 2.0D, 4.0D};

        for (int index = 0; index < speeds.length; index++) {
            simulation.playback(true, speeds[index]);
            assertEquals(new ViewerSimulation.State(rates[index], false, 0.0D), simulation.state());
        }
    }

    @Test
    void belowNormalSpeedTheClientStandsAndIsSteppedSoTheViewerIsNeverSlowed() {
        ViewerSimulation simulation = new ViewerSimulation();

        simulation.playback(true, 0.25D);
        assertEquals(new ViewerSimulation.State(20.0F, true, 5.0D), simulation.state());

        simulation.playback(true, 0.5D);
        assertEquals(new ViewerSimulation.State(20.0F, true, 10.0D), simulation.state());
    }

    @Test
    void aPausedPlaybackFreezesTheClientWithoutSteps() {
        ViewerSimulation simulation = new ViewerSimulation();
        simulation.playback(true, 2.0D);
        simulation.playback(false, 2.0D);
        assertEquals(new ViewerSimulation.State(40.0F, true, 0.0D), simulation.state());

        simulation.playback(false, 0.25D);
        assertEquals(new ViewerSimulation.State(20.0F, true, 0.0D), simulation.state());
    }

    @Test
    void aRecordedFreezeFreezesARunningPlaybackWithoutStepsUntilTheViewIsBuiltAgain() {
        ViewerSimulation simulation = new ViewerSimulation();
        simulation.playback(true, 0.5D);
        simulation.recorded(true);
        assertEquals(new ViewerSimulation.State(20.0F, true, 0.0D), simulation.state());

        simulation.resetView();
        assertEquals(new ViewerSimulation.State(20.0F, true, 10.0D), simulation.state());

        simulation.playback(true, 1.0D);
        simulation.recorded(true);
        assertEquals(new ViewerSimulation.State(20.0F, true, 0.0D), simulation.state());
    }
}
