package dev.voldechse.replayframework.hook.point;

import java.util.Objects;

/**
 * One change the agent makes to the server.
 *
 * @param method the method that is changed
 * @param place where in the method
 * @param insertion what is inserted there
 */
public record HookPoint(ServerMethod method, Place place, Insertion insertion) {

    /** Validates that every part is present. */
    public HookPoint {
        Objects.requireNonNull(method, "method");
        Objects.requireNonNull(place, "place");
        Objects.requireNonNull(insertion, "insertion");
    }
}
