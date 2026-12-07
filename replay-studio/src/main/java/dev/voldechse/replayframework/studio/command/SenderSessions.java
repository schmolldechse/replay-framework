package dev.voldechse.replayframework.studio.command;

import dev.voldechse.replayframework.studio.message.Messages;
import dev.voldechse.replayframework.api.remote.RemoteSession;
import dev.voldechse.replayframework.api.remote.RemoteSessionEnd;
import dev.voldechse.replayframework.studio.diagnostics.DiagnosticsAuditLog;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletionStage;
import java.util.function.Supplier;
import net.kyori.adventure.text.Component;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * The browser sessions of one command, one per sender: a new one replaces the
 * old, leaving the server ends it, and the audit log hears of its start and
 * end.
 *
 * <p>Everything but the audit of an end happens on the server thread.</p>
 *
 * @param <S> the kind of session
 */
public final class SenderSessions<S extends RemoteSession> implements AutoCloseable {

    /**
     * What a command says about its sessions.
     *
     * @param <S> the kind of session
     */
    public interface Voice<S extends RemoteSession> {

        /** Audit entry of a started session; it must not hold the link. */
        String startedEntry(S session);

        /** Audit entry of an ended session; asked for off the server thread too. */
        String endedEntry(S session, RemoteSessionEnd end);

        /** What the sender of a new session is told; the only place its link goes. */
        List<Component> opened(S session, boolean player);

        /** What the sender is told when it ends. */
        Component ended(S session, RemoteSessionEnd end, boolean player);
    }

    private final JavaPlugin plugin;
    private final DiagnosticsAuditLog audit;
    private final Voice<S> voice;
    private final Map<Object, S> sessions = new HashMap<>();
    private final Set<Object> opening = new HashSet<>();
    private boolean closed;

    /**
     * Creates the sessions of a command.
     *
     * @param plugin schedules back to the server thread
     * @param audit records starts and ends
     * @param voice what is said about a session
     */
    public SenderSessions(JavaPlugin plugin, DiagnosticsAuditLog audit, Voice<S> voice) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.audit = Objects.requireNonNull(audit, "audit");
        this.voice = Objects.requireNonNull(voice, "voice");
    }

    /**
     * Opens a session for a sender, ending the one they have.
     *
     * @param sender who starts it
     * @param operation names the command in a report of a failure
     * @param start opens the session
     * @return {@code false}, and nothing happens, while one of this sender is
     *         still being opened
     */
    public boolean open(CommandSender sender, String operation, Supplier<CompletionStage<S>> start) {
        Object owner = owner(sender);
        if (!opening.add(owner)) {
            return false;
        }
        S previous = sessions.get(owner);
        if (previous != null) {
            previous.close();
        }
        start.get().whenComplete((session, failure) -> ReplayCommand.onMain(plugin, () -> {
            opening.remove(owner);
            if (failure != null) {
                refuse(plugin, sender, operation, failure);
            } else {
                opened(sender, owner, session);
            }
        }));
        return true;
    }

    /**
     * The session of a sender.
     *
     * @param sender who may have one
     * @return their open session
     */
    public Optional<S> of(CommandSender sender) {
        return Optional.ofNullable(sessions.get(owner(sender)));
    }

    /**
     * Says something to a sender who is still there.
     *
     * @param sender who is told
     * @param lines what is said
     */
    public static void tell(CommandSender sender, List<Component> lines) {
        if (sender instanceof Player player && !player.isOnline()) {
            return;
        }
        lines.forEach(sender::sendMessage);
    }

    /**
     * Tells a sender why an operation on a session failed. The framework's
     * refusals say what is wrong and are passed on; anything else is only
     * logged. Called on the server thread.
     *
     * @param plugin logs the failure
     * @param sender who asked
     * @param operation what failed
     * @param failure why
     */
    public static void refuse(JavaPlugin plugin, CommandSender sender, String operation, Throwable failure) {
        Throwable cause = ReplayCommand.unwrap(failure);
        if ((cause instanceof IllegalStateException || cause instanceof IllegalArgumentException)
                && cause.getMessage() != null) {
            tell(sender, List.of(Messages.line(sender, Messages.Kind.ERROR, "studio.error.refused",
                    Messages.arg("operation", Messages.text(operation)),
                    Messages.arg("reason", cause.getMessage()))));
        } else {
            ReplayCommand.reportFailure(plugin, sender, operation, failure);
        }
    }

    @Override
    public void close() {
        closed = true;
        List.copyOf(sessions.values()).forEach(RemoteSession::close);
    }

    private void opened(CommandSender sender, Object owner, S session) {
        audit.record(sender, voice.startedEntry(session));
        sessions.put(owner, session);
        session.ended().thenAccept(end -> {
            // Written on this thread: at shutdown no task reaches the server thread anymore.
            audit.record(sender, voice.endedEntry(session, end));
            ReplayCommand.onMain(plugin, () -> {
                sessions.remove(owner, session);
                tell(sender, List.of(voice.ended(session, end, sender instanceof Player)));
            });
        });
        if (closed || sender instanceof Player player && !player.isOnline()) {
            session.close();
            return;
        }
        tell(sender, voice.opened(session, sender instanceof Player));
    }

    private static Object owner(CommandSender sender) {
        return sender instanceof Player player ? player.getUniqueId() : sender.getName();
    }
}
