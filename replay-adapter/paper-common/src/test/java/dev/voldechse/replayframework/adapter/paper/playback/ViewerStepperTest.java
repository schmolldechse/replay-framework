package dev.voldechse.replayframework.adapter.paper.playback;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class ViewerStepperTest {

    private final List<Integer> steps = new ArrayList<>();
    private final ViewerSimulation simulation = new ViewerSimulation();
    private final ViewerStepper stepper = new ViewerStepper(simulation, steps::add);

    @Test
    void aQuarterOfNormalSpeedStepsEveryFourthTick() {
        simulation.playback(true, 0.25D);

        for (int tick = 0; tick < 8; tick++) {
            stepper.tick();
        }

        assertEquals(List.of(1, 1), steps);
    }

    @Test
    void halfOfNormalSpeedStepsEverySecondTick() {
        simulation.playback(true, 0.5D);

        for (int tick = 0; tick < 6; tick++) {
            stepper.tick();
        }

        assertEquals(List.of(1, 1, 1), steps);
    }

    @Test
    void aSecondOfTicksStepsExactlyTheStepsPerSecond() {
        simulation.playback(true, 0.25D);

        for (int tick = 0; tick < 20; tick++) {
            stepper.tick();
        }

        assertEquals(5, steps.stream().mapToInt(Integer::intValue).sum());
    }

    @Test
    void nothingStepsWhilePausedOrAtNormalSpeedAndNothingIsCarriedOver() {
        simulation.playback(true, 0.25D);
        stepper.tick();
        stepper.tick();
        simulation.playback(false, 0.25D);
        stepper.tick();
        simulation.playback(true, 1.0D);
        for (int tick = 0; tick < 10; tick++) {
            stepper.tick();
        }
        simulation.playback(true, 0.25D);
        stepper.tick();
        stepper.tick();
        stepper.tick();

        assertEquals(List.of(), steps);
    }
}
