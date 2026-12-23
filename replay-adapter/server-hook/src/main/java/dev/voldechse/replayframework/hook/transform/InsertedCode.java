package dev.voldechse.replayframework.hook.transform;

import dev.voldechse.replayframework.hook.Observer;
import dev.voldechse.replayframework.hook.ServerHook;
import dev.voldechse.replayframework.hook.event.ServerEvent;
import dev.voldechse.replayframework.hook.point.HookPoint;
import dev.voldechse.replayframework.hook.point.Insertion;
import dev.voldechse.replayframework.hook.point.Value;
import java.lang.classfile.CodeBuilder;
import java.lang.classfile.TypeKind;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.List;

/**
 * Writes what a {@link HookPoint} inserts at one place. The stack is the same
 * before and after it, so the method around it does not notice.
 */
final class InsertedCode {

    private static final ClassDesc HOOK = descriptor(ServerHook.class);
    private static final ClassDesc EVENT = descriptor(ServerEvent.class);
    private static final ClassDesc OBSERVER = descriptor(Observer.class);

    private final HookPoint point;
    private final MethodTypeDesc method;
    private Local called;
    private Local returned;

    /** @param method the type of the method as this server has it */
    InsertedCode(HookPoint point, MethodTypeDesc method) {
        this.point = point;
        this.method = method;
    }

    /** Keeps the object of a call the insertion asks for, which is on top of the stack when nothing is passed. */
    void beforeCall(CodeBuilder code, InvokeInstruction call) {
        if (uses(Value.Called.class)) {
            if (call.typeSymbol().parameterCount() > 0) {
                throw new IllegalStateException(
                        point.method() + ": the object of a call with arguments is out of reach");
            }
            called = keep(code, call.owner().asSymbol());
        }
    }

    /** Keeps what a call returned. A constructor returns nothing, and leaves its object on the stack. */
    void afterCall(CodeBuilder code, InvokeInstruction call) {
        if (uses(Value.Returned.class)) {
            returned = keep(code, call.name().equalsString(ConstantDescs.INIT_NAME)
                    ? call.owner().asSymbol()
                    : call.typeSymbol().returnType());
        }
    }

    void write(CodeBuilder code) {
        switch (point.insertion()) {
            case Insertion.Report report -> report(code, report);
            case Insertion.AnswerObserverFalse rule -> {
                load(code, rule.argument());
                code.instanceOf(OBSERVER).ifThen(observer -> observer.iconst_0().ireturn());
            }
            case Insertion.ReadFalseForObserver rule -> {
                load(code, rule.argument());
                code.instanceOf(OBSERVER).iconst_1().ixor().iand();
            }
        }
    }

    /** {@code ServerHook.happened(new Event(values...))}. */
    private void report(CodeBuilder code, Insertion.Report report) {
        ClassDesc event = descriptor(report.event());
        code.new_(event).dup();
        List<ClassDesc> components = new ArrayList<>();
        for (RecordComponent component : report.event().getRecordComponents()) {
            ClassDesc expected = descriptor(component.getType());
            ClassDesc actual = load(code, report.values().get(components.size()));
            if (!actual.equals(expected) && (actual.isPrimitive() || !expected.equals(ConstantDescs.CD_Object))) {
                throw new IllegalStateException(point.method() + ": " + component.getName() + " of "
                        + report.event().getSimpleName() + " is no " + actual.displayName());
            }
            components.add(expected);
        }
        code.invokespecial(event, ConstantDescs.INIT_NAME, MethodTypeDesc.of(ConstantDescs.CD_void, components))
                .invokestatic(HOOK, "happened", MethodTypeDesc.of(ConstantDescs.CD_void, EVENT));
    }

    /** Puts a value on the stack and returns its type. */
    private ClassDesc load(CodeBuilder code, Value value) {
        return switch (value) {
            case Value.Self self -> {
                code.aload(code.receiverSlot());
                yield owner();
            }
            case Value.Argument argument -> {
                ClassDesc type = method.parameterType(argument.index());
                code.loadLocal(TypeKind.from(type), code.parameterSlot(argument.index()));
                yield type;
            }
            case Value.Field field -> {
                ClassDesc type = ClassDesc.ofDescriptor(field.descriptor());
                code.aload(code.receiverSlot()).getfield(owner(), field.name(), type);
                yield type;
            }
            case Value.Called ignored -> called.load(code);
            case Value.Returned ignored -> returned.load(code);
        };
    }

    private ClassDesc owner() {
        return ClassDesc.ofInternalName(point.method().owner());
    }

    private boolean uses(Class<? extends Value> kind) {
        return point.insertion() instanceof Insertion.Report report
                && report.values().stream().anyMatch(kind::isInstance);
    }

    /** Copies the top of the stack to a new local variable. */
    private static Local keep(CodeBuilder code, ClassDesc type) {
        TypeKind kind = TypeKind.from(type);
        int slot = code.allocateLocal(kind);
        if (kind.slotSize() == 2) {
            code.dup2();
        } else {
            code.dup();
        }
        code.storeLocal(kind, slot);
        return new Local(slot, type);
    }

    private static ClassDesc descriptor(Class<?> type) {
        return type.describeConstable().orElseThrow();
    }

    /** A value kept in a local variable. */
    private record Local(int slot, ClassDesc type) {

        ClassDesc load(CodeBuilder code) {
            code.loadLocal(TypeKind.from(type), slot);
            return type;
        }
    }
}
