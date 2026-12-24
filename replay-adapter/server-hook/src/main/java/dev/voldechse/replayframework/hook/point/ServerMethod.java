package dev.voldechse.replayframework.hook.point;

import java.lang.classfile.MethodModel;
import java.util.Objects;
import java.util.Set;

/**
 * A method of the server.
 *
 * @param owner internal name of its class
 * @param name its name
 * @param descriptors its descriptor in each server version that differs, so
 *                    that a method with a changed signature is not hooked
 */
public record ServerMethod(String owner, String name, Set<String> descriptors) {

    /** Validates the names. */
    public ServerMethod {
        Objects.requireNonNull(owner, "owner");
        Objects.requireNonNull(name, "name");
        descriptors = Set.copyOf(descriptors);
    }

    public static ServerMethod of(String owner, String name, String... descriptors) {
        return new ServerMethod(owner, name, Set.of(descriptors));
    }

    /** Inserts at the start of the method. */
    public HookPoint atStart(Insertion insertion) {
        return new HookPoint(this, new Place.Start(), insertion);
    }

    /** Inserts wherever the method returns normally. */
    public HookPoint atEnd(Insertion insertion) {
        return new HookPoint(this, new Place.End(), insertion);
    }

    /** Inserts after the method called another one. A constructor is named {@code <init>}. */
    public HookPoint afterCall(String owner, String name, Insertion insertion) {
        return new HookPoint(this, new Place.Call(owner, name), insertion);
    }

    /** Inserts after the method read a field. */
    public HookPoint afterRead(String owner, String name, Insertion insertion) {
        return new HookPoint(this, new Place.Read(owner, name), insertion);
    }

    /** Whether this is the method. */
    public boolean matches(MethodModel method) {
        return method.methodName().equalsString(name) && descriptors.contains(method.methodType().stringValue());
    }

    /** Names the method in messages. */
    @Override
    public String toString() {
        return owner.substring(owner.lastIndexOf('/') + 1) + '.' + name;
    }
}
