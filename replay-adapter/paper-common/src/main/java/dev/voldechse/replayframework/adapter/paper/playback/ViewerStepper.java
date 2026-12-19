package dev.voldechse.replayframework.adapter.paper.playback;

import java.util.Objects;
import java.util.function.IntConsumer;

/**
 * Turns the steps per second of a {@link ViewerSimulation} into whole single
 * steps, one {@link #tick} per game tick of 50 ms. What does not make a whole
 * step is carried to the next tick; nothing is carried while the client does
 * not step.
 */
final class ViewerStepper {

    private static final double TICKS_PER_SECOND = 20.0D;

    private final ViewerSimulation simulation;
    private final IntConsumer step;
    private double owed;

    ViewerStepper(ViewerSimulation simulation, IntConsumer step) {
        this.simulation = Objects.requireNonNull(simulation, "simulation");
        this.step = Objects.requireNonNull(step, "step");
    }

    /** Called once per game tick. */
    void tick() {
        double perSecond = simulation.state().stepsPerSecond();
        if (perSecond <= 0.0D) {
            owed = 0.0D;
            return;
        }
        owed += perSecond / TICKS_PER_SECOND;
        int whole = (int) owed;
        if (whole > 0) {
            owed -= whole;
            step.accept(whole);
        }
    }
}
