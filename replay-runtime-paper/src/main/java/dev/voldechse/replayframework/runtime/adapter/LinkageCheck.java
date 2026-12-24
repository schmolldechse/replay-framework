package dev.voldechse.replayframework.runtime.adapter;

import java.lang.classfile.ClassFile;
import java.lang.classfile.constantpool.ClassEntry;
import java.lang.classfile.constantpool.FieldRefEntry;
import java.lang.classfile.constantpool.MemberRefEntry;
import java.lang.classfile.constantpool.PoolEntry;
import java.lang.invoke.MethodType;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;

/**
 * Finds what an adapter uses and the running server does not have.
 *
 * <p>Java resolves a method when it is first called, so an adapter that does
 * not fit a hotfix would otherwise fail in the middle of a recording. The
 * check resolves every class, method and field the adapter's class files name
 * before the adapter is opened.</p>
 */
final class LinkageCheck {

    private final ClassLoader server;
    private final Set<String> seen = new HashSet<>();
    private final SortedSet<String> missing = new TreeSet<>();

    private LinkageCheck(ClassLoader server) {
        this.server = server;
    }

    /**
     * @param classes the adapter's class files
     * @param server a class loader that sees the server's classes
     * @param own prefixes of internal class names the adapter brings along
     * @return the missing classes and members, readable and in order, empty when the adapter fits
     */
    static SortedSet<String> missing(Collection<byte[]> classes, ClassLoader server, Set<String> own) {
        LinkageCheck check = new LinkageCheck(server);
        for (byte[] bytes : classes) {
            for (PoolEntry entry : ClassFile.of().parse(bytes).constantPool()) {
                if (entry instanceof MemberRefEntry member && foreign(member.owner().asInternalName(), own)) {
                    check.member(member);
                } else if (entry instanceof ClassEntry type && foreign(type.asInternalName(), own)) {
                    check.type(type.asInternalName());
                }
            }
        }
        return check.missing;
    }

    /** The JDK is there, arrays have only members of the JDK, and the adapter's own classes are in its jar. */
    private static boolean foreign(String owner, Set<String> own) {
        return !owner.startsWith("[")
                && !owner.startsWith("java/")
                && !owner.startsWith("javax/")
                && !owner.startsWith("jdk/")
                && own.stream().noneMatch(owner::startsWith);
    }

    private Class<?> type(String internalName) {
        String name = internalName.replace('/', '.');
        try {
            return Class.forName(name, false, server);
        } catch (ClassNotFoundException | LinkageError absent) {
            missing.add(name);
            return null;
        }
    }

    private void member(MemberRefEntry member) {
        String owner = member.owner().asInternalName();
        String name = member.name().stringValue();
        String descriptor = member.type().stringValue();
        if (!seen.add(owner + '.' + name + descriptor)) {
            return;
        }
        Class<?> type = type(owner);
        // The missing class says more than each of its members.
        if (type != null && !has(type, member instanceof FieldRefEntry, name, descriptor)) {
            missing.add(type.getName() + '.' + name + descriptor);
        }
    }

    private static boolean has(Class<?> owner, boolean field, String name, String descriptor) {
        try {
            if (name.equals("<init>")) {
                for (Constructor<?> constructor : owner.getDeclaredConstructors()) {
                    if (MethodType.methodType(void.class, constructor.getParameterTypes())
                            .descriptorString().equals(descriptor)) {
                        return true;
                    }
                }
                return false;
            }
            for (Class<?> type : withSupertypes(owner)) {
                if (field ? hasField(type, name, descriptor) : hasMethod(type, name, descriptor)) {
                    return true;
                }
            }
            return false;
        } catch (LinkageError absent) {
            return false;
        }
    }

    private static boolean hasField(Class<?> type, String name, String descriptor) {
        for (Field field : type.getDeclaredFields()) {
            if (field.getName().equals(name) && field.getType().descriptorString().equals(descriptor)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasMethod(Class<?> type, String name, String descriptor) {
        for (Method method : type.getDeclaredMethods()) {
            if (method.getName().equals(name)
                    && MethodType.methodType(method.getReturnType(), method.getParameterTypes())
                            .descriptorString().equals(descriptor)) {
                return true;
            }
        }
        return false;
    }

    /** The type and everything it inherits from. An interface also has the methods of {@link Object}. */
    private static Set<Class<?>> withSupertypes(Class<?> type) {
        Set<Class<?>> types = new LinkedHashSet<>();
        Deque<Class<?>> open = new ArrayDeque<>();
        open.add(type);
        while (!open.isEmpty()) {
            Class<?> next = open.poll();
            if (types.add(next)) {
                if (next.getSuperclass() != null) {
                    open.add(next.getSuperclass());
                }
                open.addAll(Set.of(next.getInterfaces()));
            }
        }
        types.add(Object.class);
        return types;
    }
}
