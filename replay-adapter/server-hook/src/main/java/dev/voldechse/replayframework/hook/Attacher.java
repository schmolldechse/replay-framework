package dev.voldechse.replayframework.hook;

import com.sun.tools.attach.VirtualMachine;

/**
 * Loads the agent into the server. Java does not let a process attach to
 * itself, so this runs as a short-lived process of its own.
 */
public final class Attacher {

    private Attacher() {
    }

    /** @param args the server's process ID and the agent jar */
    public static void main(String[] args) throws Exception {
        VirtualMachine server = VirtualMachine.attach(args[0]);
        try {
            server.loadAgent(args[1]);
        } finally {
            server.detach();
        }
    }
}
