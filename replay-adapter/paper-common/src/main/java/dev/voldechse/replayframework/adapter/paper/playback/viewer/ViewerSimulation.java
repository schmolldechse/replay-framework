package dev.voldechse.replayframework.adapter.paper.playback.viewer;

/**
 * How the viewer's client simulates the world: whether its ticking stands and
 * at which rate it runs. The playback decides it, from whether the playback
 * runs, its speed and whether the recording had its ticking frozen. Nothing
 * else sets it, so the client never follows the live server's ticking.
 *
 * <p>The viewer is a neutral observer: the client moves the viewer with the
 * same ticking as the world, so the ticking never runs below its normal rate.
 * Above normal speed the rate is raised, which does not move the viewer
 * faster. Below normal speed it stays normal: the playback slows what the
 * recording moves by sending its packets slowly, and the client smooths them
 * with its normal ticking. What the client itself simulates, such as arrows in
 * flight, then runs at normal speed between those packets.</p>
 */
public final class ViewerSimulation {

    /** The rate of a client's ticking at normal speed. */
    public static final float NORMAL_RATE = 20.0F;

    /**
     * @param rate ticks per second the client runs at when it runs
     * @param frozen whether the client's ticking stands
     */
    public record State(float rate, boolean frozen) {
    }

    private boolean running;
    private double speed = 1.0D;
    private boolean recordedFrozen;

    /** Sets whether the playback runs and at which multiple of normal speed. */
    public synchronized void playback(boolean running, double speed) {
        this.running = running;
        this.speed = speed;
    }

    /** Notes that the recording froze its ticking, or let it run again. */
    public synchronized void recorded(boolean frozen) {
        this.recordedFrozen = frozen;
    }

    /** Forgets the recording's ticking, when the view is built again. */
    public synchronized void resetView() {
        recordedFrozen = false;
    }

    /** What the viewer's client is set to now. */
    public synchronized State state() {
        return new State((float) (NORMAL_RATE * Math.max(1.0D, speed)), !running || recordedFrozen);
    }
}
