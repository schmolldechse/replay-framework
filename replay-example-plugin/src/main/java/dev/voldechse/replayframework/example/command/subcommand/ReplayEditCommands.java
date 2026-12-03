package dev.voldechse.replayframework.example.command.subcommand;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.metadata.editor.MetadataEditorListener;
import dev.voldechse.replayframework.api.metadata.editor.MetadataEditorService;
import dev.voldechse.replayframework.api.metadata.editor.MetadataEditorSession;
import dev.voldechse.replayframework.api.metadata.editor.MetadataFieldChange;
import dev.voldechse.replayframework.api.metadata.editor.MetadataProposal;
import dev.voldechse.replayframework.api.remote.RemoteSessionEnd;
import dev.voldechse.replayframework.example.command.ChatText;
import dev.voldechse.replayframework.example.command.ReplayCommand;
import dev.voldechse.replayframework.example.command.SenderSessions;
import dev.voldechse.replayframework.example.command.argument.ReplaySuggestions;
import dev.voldechse.replayframework.example.diagnostics.DiagnosticsAuditLog;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * {@code /replay edit}: lets a browser edit the metadata of a stored replay.
 * The browser only proposes; whoever started the editor reviews a proposal
 * with {@code apply <code>} and writes it with {@code confirm <code>}. The
 * permission is checked again then. The audit log names the replay, the
 * revision and the changed fields, never the link or a value.
 *
 * <p>Every method is called on the server thread.</p>
 */
public final class ReplayEditCommands implements Listener, AutoCloseable {

    /** Longest value a chat line shows before the rest moves to the hover. */
    static final int SHOWN_CHARACTERS = 60;

    private final JavaPlugin plugin;
    private final Supplier<ReplayCommand.Context> contextSupplier;
    private final ReplaySuggestions suggestions;
    private final DiagnosticsAuditLog audit;
    private final SenderSessions<MetadataEditorSession> sessions;

    public ReplayEditCommands(
            JavaPlugin plugin,
            Supplier<ReplayCommand.Context> contextSupplier,
            ReplaySuggestions suggestions,
            DiagnosticsAuditLog audit) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.contextSupplier = Objects.requireNonNull(contextSupplier, "contextSupplier");
        this.suggestions = Objects.requireNonNull(suggestions, "suggestions");
        this.audit = Objects.requireNonNull(audit, "audit");
        this.sessions = new SenderSessions<>(plugin, audit, new EditorVoice());
    }

    /** {@code /replay edit}. */
    public LiteralArgumentBuilder<CommandSourceStack> build() {
        return Commands.literal("edit")
                .requires(ReplayCommand.permission(ReplayCommand.METADATA_WRITE_PERMISSION))
                .then(Commands.literal("stop").executes(this::stop))
                .then(withCode("apply", this::review))
                .then(withCode("confirm", this::confirm))
                .then(withCode("discard", this::discard))
                .then(Commands.argument("replay", StringArgumentType.word())
                        .suggests(suggestions.replayIds())
                        .executes(this::start));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        sessions.of(event.getPlayer()).ifPresent(MetadataEditorSession::close);
    }

    /** Ends every editor started by these commands. */
    @Override
    public void close() {
        sessions.close();
    }

    private static LiteralArgumentBuilder<CommandSourceStack> withCode(
            String literal, com.mojang.brigadier.Command<CommandSourceStack> command) {
        return Commands.literal(literal)
                .then(Commands.argument("code", StringArgumentType.word()).executes(command));
    }

    private int start(CommandContext<CommandSourceStack> command) throws CommandSyntaxException {
        ReplayCommand.requirePermission(command.getSource(), ReplayCommand.METADATA_WRITE_PERMISSION);
        ReplayCommand.Context runtime = ReplayCommand.requireContext(contextSupplier);
        MetadataEditorService editors = runtime.framework().metadataEditor();
        if (!editors.available()) {
            throw ReplayCommand.syntax(
                    "The editor is not configured; see editor and relay of the framework configuration");
        }
        ReplayId replayId = ReplayCommand.replayId(StringArgumentType.getString(command, "replay"));
        CommandSender sender = command.getSource().getSender();
        boolean player = sender instanceof Player;
        MetadataEditorListener listener = new MetadataEditorListener() {
            @Override
            public void browserConnected(int browsers) {
                say(sender, connected(replayId, browsers, player));
            }

            @Override
            public void changeProposed() {
                say(sender, proposed(replayId, player));
            }
        };
        boolean opening = sessions.open(sender, "Metadata editor", () -> {
            ReplayCommand.message(sender, "Opening the metadata of replay " + replayId.value() + " ...");
            return editors.start(replayId, listener);
        });
        if (!opening) {
            throw ReplayCommand.syntax("An editor is already being opened");
        }
        return 1;
    }

    private int review(CommandContext<CommandSourceStack> command) throws CommandSyntaxException {
        ReplayCommand.requirePermission(command.getSource(), ReplayCommand.METADATA_WRITE_PERMISSION);
        CommandSender sender = command.getSource().getSender();
        MetadataEditorSession session = session(sender);
        MetadataProposal proposal = proposal(session, command);
        SenderSessions.tell(sender, review(session.replayId(), proposal, sender instanceof Player));
        return 1;
    }

    private int confirm(CommandContext<CommandSourceStack> command) throws CommandSyntaxException {
        ReplayCommand.requirePermission(command.getSource(), ReplayCommand.METADATA_WRITE_PERMISSION);
        CommandSender sender = command.getSource().getSender();
        MetadataEditorSession session = session(sender);
        MetadataProposal proposal = proposal(session, command);
        session.apply(proposal.code()).whenComplete((written, failure) -> {
            if (failure == null) {
                // Written on this thread: the change is stored, whatever happens to the server now.
                audit.record(sender, appliedEntry(session.replayId(), written.revision(), proposal));
                say(sender, line("Metadata of " + session.replayId().value() + " is now at revision "
                        + written.revision() + ".", sender instanceof Player));
            } else {
                ReplayCommand.onMain(plugin, () -> SenderSessions.refuse(
                        plugin, sender, "Metadata change", failure));
            }
        });
        return 1;
    }

    private int discard(CommandContext<CommandSourceStack> command) throws CommandSyntaxException {
        ReplayCommand.requirePermission(command.getSource(), ReplayCommand.METADATA_WRITE_PERMISSION);
        CommandSender sender = command.getSource().getSender();
        MetadataEditorSession session = session(sender);
        if (!session.discard(StringArgumentType.getString(command, "code"))) {
            throw ReplayCommand.syntax("No open proposal has this code");
        }
        SenderSessions.tell(sender, List.of(line("Change discarded.", sender instanceof Player)));
        return 1;
    }

    private int stop(CommandContext<CommandSourceStack> command) throws CommandSyntaxException {
        ReplayCommand.requirePermission(command.getSource(), ReplayCommand.METADATA_WRITE_PERMISSION);
        session(command.getSource().getSender()).close();
        return 1;
    }

    private MetadataEditorSession session(CommandSender sender) throws CommandSyntaxException {
        return sessions.of(sender).orElseThrow(() -> ReplayCommand.syntax("You have no open editor"));
    }

    private static MetadataProposal proposal(
            MetadataEditorSession session, CommandContext<CommandSourceStack> command)
            throws CommandSyntaxException {
        return session.proposal(StringArgumentType.getString(command, "code"))
                .orElseThrow(() -> ReplayCommand.syntax(
                        "No open proposal has this code; the editor shows the current one"));
    }

    private void say(CommandSender sender, Component line) {
        ReplayCommand.onMain(plugin, () -> SenderSessions.tell(sender, List.of(line)));
    }

    private static Component line(String text, boolean player) {
        Component line = Component.text(text);
        return player ? ChatText.prefix().append(line) : line;
    }

    static List<Component> chat(ReplayId replayId, URI link) {
        String about = "Metadata of replay " + replayId.value()
                + "\nAnyone with the link can read it and propose changes."
                + "\nNothing is written until you confirm it here.";
        return List.of(ChatText.prefix()
                .append(Component.text("Editor open. "))
                .append(ChatText.button("Open metadata editor", ClickEvent.openUrl(link.toString()), about))
                .append(Component.space())
                .append(ChatText.button("Stop", ClickEvent.runCommand("/replay edit stop"),
                        "Ends the editor. Leaving the server ends it too.")));
    }

    /** The console cannot click, so it gets the link as text, which its log then holds. */
    static List<Component> console(ReplayId replayId, URI link) {
        return List.of(
                Component.text("Metadata editor of replay " + replayId.value() + " open: " + link),
                Component.text("The link is now in the server log. Anyone with it can read the metadata"
                        + " and propose changes until the editor ends (/replay edit stop)."));
    }

    static Component connected(ReplayId replayId, int browsers, boolean player) {
        String text = "A browser connected to your editor of " + replayId.value()
                + " (" + browsers + " connected). Not you? /replay edit stop";
        return player ? ChatText.prefix().append(ChatText.warning(text)) : Component.text(text);
    }

    /** Without the code: whoever confirms is meant to have seen the change in the browser. */
    static Component proposed(ReplayId replayId, boolean player) {
        String text = "A browser proposed a change to " + replayId.value()
                + ". Its editor shows the command to review it. Not you? /replay edit stop";
        return player ? ChatText.prefix().append(ChatText.warning(text)) : Component.text(text);
    }

    /** What a proposal would write, with the way to confirm it. */
    static List<Component> review(ReplayId replayId, MetadataProposal proposal, boolean player) {
        List<Component> lines = new ArrayList<>();
        lines.add(line("Proposed change to " + replayId.value()
                + " (revision " + proposal.baseRevision() + "):", player));
        for (MetadataFieldChange change : proposal.changes()) {
            lines.add(Component.text("  " + change.field() + ": ")
                    .append(value(change.before(), "(not set)", player))
                    .append(Component.text(" → "))
                    .append(value(change.after(), "(removed)", player)));
        }
        String confirm = "/replay edit confirm " + proposal.code();
        String discard = "/replay edit discard " + proposal.code();
        lines.add(player
                ? ChatText.prefix()
                        .append(ChatText.button("Confirm", ClickEvent.runCommand(confirm),
                                "Writes the change as a new metadata revision."))
                        .append(Component.space())
                        .append(ChatText.button("Discard", ClickEvent.runCommand(discard),
                                "Drops the change. Nothing is written."))
                : Component.text("Run " + confirm.substring(1) + " to write it, or "
                        + discard.substring(1) + " to drop it."));
        return List.copyOf(lines);
    }

    /** Shown as plain text, whatever it holds. The console gets all of it. */
    private static Component value(Optional<String> value, String absent, boolean player) {
        if (value.isEmpty()) {
            return Component.text(absent);
        }
        String full = value.get();
        if (!player) {
            return Component.text(full);
        }
        String flat = full.replace('\r', ' ').replace('\n', ' ').replace('§', '?');
        if (flat.length() <= SHOWN_CHARACTERS && flat.equals(full)) {
            return Component.text(flat.isEmpty() ? "(empty)" : flat);
        }
        String shortened = flat.length() <= SHOWN_CHARACTERS
                ? flat
                : flat.substring(0, SHOWN_CHARACTERS) + "…";
        return Component.text(shortened)
                .hoverEvent(HoverEvent.showText(Component.text(full.replace('§', '?'))));
    }

    static String startedEntry(ReplayId replayId) {
        return "edit=started replay=" + replayId.value();
    }

    static String appliedEntry(ReplayId replayId, long revision, MetadataProposal proposal) {
        return "edit=applied replay=%s revision=%d fields=%s".formatted(
                replayId.value(), revision,
                proposal.changes().stream().map(MetadataFieldChange::field).collect(Collectors.joining(",")));
    }

    static String endedEntry(ReplayId replayId, RemoteSessionEnd end) {
        return "edit=ended replay=%s reason=%s connections=%d".formatted(
                replayId.value(), end.reason().name().toLowerCase(Locale.ROOT), end.connections());
    }

    private static final class EditorVoice implements SenderSessions.Voice<MetadataEditorSession> {

        @Override
        public String startedEntry(MetadataEditorSession session) {
            return ReplayEditCommands.startedEntry(session.replayId());
        }

        @Override
        public String endedEntry(MetadataEditorSession session, RemoteSessionEnd end) {
            return ReplayEditCommands.endedEntry(session.replayId(), end);
        }

        @Override
        public List<Component> opened(MetadataEditorSession session, boolean player) {
            return player ? chat(session.replayId(), session.link()) : console(session.replayId(), session.link());
        }

        @Override
        public Component ended(MetadataEditorSession session, RemoteSessionEnd end, boolean player) {
            String why = switch (end.reason()) {
                case STOPPED -> "stopped";
                case NO_BROWSER -> "no browser connected";
                case BROWSERS_GONE -> "the browser left";
                case IDLE -> "unused for too long";
                case RELAY_LOST -> "the relay connection broke";
                case SHUTDOWN -> "the server is shutting down";
            };
            return line("Editor of " + session.replayId().value() + " ended: " + why + ".", player);
        }
    }
}
