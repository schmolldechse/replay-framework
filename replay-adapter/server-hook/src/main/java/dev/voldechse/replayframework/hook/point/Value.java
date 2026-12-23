package dev.voldechse.replayframework.hook.point;

/** Something the inserted code can reach at its place. */
public sealed interface Value {

    /** The object the method belongs to. */
    record Self() implements Value {
    }

    /**
     * An argument the method was called with.
     *
     * @param index its position, from zero
     */
    record Argument(int index) implements Value {
    }

    /**
     * A field of the object the method belongs to.
     *
     * @param name its name
     * @param descriptor its type
     */
    record Field(String name, String descriptor) implements Value {
    }

    /** The object whose method was called, at a {@link Place.Call} of a method without arguments. */
    record Called() implements Value {
    }

    /** What the call returned, or the object it constructed, at a {@link Place.Call}. */
    record Returned() implements Value {
    }

    static Value self() {
        return new Self();
    }

    static Value argument(int index) {
        return new Argument(index);
    }

    static Value field(String name, String descriptor) {
        return new Field(name, descriptor);
    }

    static Value called() {
        return new Called();
    }

    static Value returned() {
        return new Returned();
    }
}
