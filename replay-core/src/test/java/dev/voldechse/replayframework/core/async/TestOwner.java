package dev.voldechse.replayframework.core.async;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * An owner without a thread: work runs on the thread that hands it over, before
 * {@link #execute} returns, with a pass after each. What belongs elsewhere
 * runs at once as well, or when the test says so.
 */
public final class TestOwner implements Owner {

    private final Deque<Runnable> waiting = new ArrayDeque<>();
    private final List<Runnable> elsewhere = new ArrayList<>();
    private LongSupplier pass = () -> IDLE;
    private Consumer<Throwable> failed = failure -> {
        throw new AssertionError(failure);
    };
    private boolean holding;
    private boolean running;
    private boolean over;
    private boolean suspended;

    @Override
    public void bind(LongSupplier pass, Consumer<Throwable> failed) {
        this.pass = pass;
        this.failed = failed;
    }

    @Override
    public void execute(Runnable work) {
        waiting.add(work);
        if (running || suspended) {
            return;
        }
        running = true;
        try {
            int passes = 0;
            for (Runnable next = waiting.poll(); next != null; next = waiting.poll()) {
                try {
                    next.run();
                    while (!over && pass.getAsLong() == 0L) {
                        if (++passes > 100_000) {
                            throw new AssertionError("the passes never rest");
                        }
                    }
                } catch (RuntimeException failure) {
                    failed.accept(failure);
                }
            }
        } finally {
            running = false;
        }
    }

    @Override
    public <T> void elsewhere(Callable<T> work, BiConsumer<? super T, Throwable> then) {
        Runnable run = () -> {
            try {
                T result = work.call();
                execute(() -> then.accept(result, null));
            } catch (Throwable failure) {
                execute(() -> then.accept(null, failure));
            }
        };
        if (holding) {
            elsewhere.add(run);
        } else {
            run.run();
        }
    }

    @Override
    public void end() {
        over = true;
    }

    /** Lets the owner look at what is due, as its thread does by itself. */
    public void pass() {
        execute(() -> {
        });
    }

    /** The owner is busy: work waits until {@link #resume}. */
    public void suspend() {
        suspended = true;
    }

    /** The owner goes on with the work that waited. */
    public void resume() {
        suspended = false;
        pass();
    }

    /** From now on what belongs elsewhere waits until {@link #release} runs it. */
    public void hold() {
        holding = true;
    }

    /** How much waits. */
    public int held() {
        return elsewhere.size();
    }

    /** Runs one of what waits. */
    public void release(int index) {
        elsewhere.remove(index).run();
    }

    /** Runs all that waits and what comes of it, and holds nothing back any more. */
    public void releaseAll() {
        holding = false;
        while (!elsewhere.isEmpty()) {
            release(0);
        }
    }

    /** Whether the owner has ended. */
    public boolean over() {
        return over;
    }
}
