package dev.voldechse.replayframework.hook.point;

import dev.voldechse.replayframework.hook.event.ServerEvent;
import java.util.List;
import java.util.Objects;

/** What the agent inserts at a place. */
public sealed interface Insertion {

    /**
     * Reports an event to {@link dev.voldechse.replayframework.hook.ServerHook}.
     *
     * @param event the event's record
     * @param values its components, in order
     */
    record Report(Class<? extends ServerEvent> event, List<Value> values) implements Insertion {

        /** Validates that there is a value for every component. */
        public Report {
            Objects.requireNonNull(event, "event");
            values = List.copyOf(values);
            if (values.size() != event.getRecordComponents().length) {
                throw new IllegalArgumentException(event.getSimpleName() + " has another number of components");
            }
        }
    }

    /**
     * The method answers {@code false} at once when an argument is an
     * {@link dev.voldechse.replayframework.hook.Observer}.
     *
     * @param argument the argument
     */
    record AnswerObserverFalse(Value.Argument argument) implements Insertion {
    }

    /**
     * A setting that was just read is {@code false} when an argument is an
     * {@link dev.voldechse.replayframework.hook.Observer}.
     *
     * @param argument the argument
     */
    record ReadFalseForObserver(Value.Argument argument) implements Insertion {
    }

    static Insertion report(Class<? extends ServerEvent> event, Value... values) {
        return new Report(event, List.of(values));
    }

    static Insertion answerObserverFalse(int argument) {
        return new AnswerObserverFalse(new Value.Argument(argument));
    }

    static Insertion readFalseForObserver(int argument) {
        return new ReadFalseForObserver(new Value.Argument(argument));
    }
}
