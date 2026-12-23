package dev.voldechse.replayframework.hook.point;

import java.lang.classfile.CodeElement;
import java.lang.classfile.Opcode;
import java.lang.classfile.instruction.FieldInstruction;
import java.lang.classfile.instruction.InvokeInstruction;
import java.lang.classfile.instruction.ReturnInstruction;

/** Where in a method something is inserted. */
public sealed interface Place {

    /** Whether this instruction is the place; the start of a method is before all of them. */
    boolean is(CodeElement instruction);

    /** Before the first instruction. */
    record Start() implements Place {
        @Override
        public boolean is(CodeElement instruction) {
            return false;
        }
    }

    /** Before every return. */
    record End() implements Place {
        @Override
        public boolean is(CodeElement instruction) {
            return instruction instanceof ReturnInstruction;
        }
    }

    /**
     * After a call.
     *
     * @param owner internal name of the class of the called method
     * @param name its name
     */
    record Call(String owner, String name) implements Place {
        @Override
        public boolean is(CodeElement instruction) {
            return instruction instanceof InvokeInstruction call
                    && call.owner().asInternalName().equals(owner)
                    && call.name().equalsString(name);
        }
    }

    /**
     * After a field was read.
     *
     * @param owner internal name of the class of the field
     * @param name its name
     */
    record Read(String owner, String name) implements Place {
        @Override
        public boolean is(CodeElement instruction) {
            return instruction instanceof FieldInstruction field
                    && field.opcode() == Opcode.GETFIELD
                    && field.owner().asInternalName().equals(owner)
                    && field.name().equalsString(name);
        }
    }
}
