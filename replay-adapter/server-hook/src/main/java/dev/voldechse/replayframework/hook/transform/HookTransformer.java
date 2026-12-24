package dev.voldechse.replayframework.hook.transform;

import dev.voldechse.replayframework.hook.point.HookPoint;
import dev.voldechse.replayframework.hook.point.Place;
import java.lang.classfile.ClassFile;
import java.lang.classfile.ClassHierarchyResolver;
import java.lang.classfile.CodeBuilder;
import java.lang.classfile.CodeElement;
import java.lang.classfile.CodeTransform;
import java.lang.classfile.MethodModel;
import java.lang.classfile.MethodTransform;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.constant.MethodTypeDesc;
import java.util.concurrent.atomic.AtomicBoolean;

/** Applies a {@link HookPoint} to the class of its method. */
public final class HookTransformer {

    private HookTransformer() {
    }

    /**
     * Returns the changed class, or {@code null} when it does not have the
     * method with this descriptor, or the method lacks the place.
     */
    public static byte[] transform(HookPoint point, byte[] original, ClassLoader loader) {
        ClassFile classFile = ClassFile.of(ClassFile.ClassHierarchyResolverOption.of(
                ClassHierarchyResolver.ofResourceParsing(loader)
                        .orElse(ClassHierarchyResolver.defaultResolver())));
        var parsed = classFile.parse(original);
        AtomicBoolean placed = new AtomicBoolean();
        byte[] changed = classFile.transformClass(parsed, (type, element) -> {
            if (element instanceof MethodModel method && point.method().matches(method)) {
                type.transformMethod(method, MethodTransform.transformingCode(
                        new Insert(point, method.methodTypeSymbol(), placed)));
            } else {
                type.with(element);
            }
        });
        return placed.get() ? changed : null;
    }

    /** Copies the instructions of one method and inserts at the place. */
    private static final class Insert implements CodeTransform {

        private final HookPoint point;
        private final MethodTypeDesc method;
        private final AtomicBoolean placed;

        private Insert(HookPoint point, MethodTypeDesc method, AtomicBoolean placed) {
            this.point = point;
            this.method = method;
            this.placed = placed;
        }

        @Override
        public void atStart(CodeBuilder code) {
            if (point.place() instanceof Place.Start) {
                insert(code, new InsertedCode(point, method));
            }
        }

        @Override
        public void accept(CodeBuilder code, CodeElement element) {
            if (!point.place().is(element)) {
                code.with(element);
                return;
            }
            InsertedCode inserted = new InsertedCode(point, method);
            switch (point.place()) {
                case Place.End end -> {
                    insert(code, inserted);
                    code.with(element);
                }
                case Place.Call call -> {
                    inserted.beforeCall(code, (InvokeInstruction) element);
                    code.with(element);
                    inserted.afterCall(code, (InvokeInstruction) element);
                    insert(code, inserted);
                }
                default -> {
                    code.with(element);
                    insert(code, inserted);
                }
            }
        }

        private void insert(CodeBuilder code, InsertedCode inserted) {
            inserted.write(code);
            placed.set(true);
        }
    }
}
