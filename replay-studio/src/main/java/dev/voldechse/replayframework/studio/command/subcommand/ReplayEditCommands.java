package dev.voldechse.replayframework.studio.command.subcommand;

import dev.voldechse.replayframework.studio.message.Messages;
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
import dev.voldechse.replayframework.studio.command.ReplayCommand;
import dev.voldechse.replayframework.studio.command.SenderSessions;
import dev.voldechse.replayframework.studio.command.argument.ReplaySuggestions;
import dev.voldechse.replayframework.studio.diagnostics.DiagnosticsAuditLog;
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
            throw ReplayCommand.syntax("studio.editor.unconfigured");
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
        boolean opening = sessions.open(sender, "studio.operation.editor", () -> {
            Messages.info(sender, "studio.editor.opening",
                    Messages.arg("id", Messages.id(sender, replayId.value())));
            return editors.start(replayId, listener);
        });
        if (!opening) {
            throw ReplayCommand.syntax("studio.editor.busy");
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
                say(sender, Messages.line(sender, Messages.Kind.SUCCESS, "studio.editor.applied",
                        Messages.arg("id", Messages.id(sender, session.replayId().value())),
                        Messages.arg("revision", written.revision())));
            } else {
                ReplayCommand.onMain(plugin, () -> SenderSessions.refuse(
                        plugin, sender, "studio.operation.metadata_write", failure));
            }
        });
        return 1;
    }

    private int discard(CommandContext<CommandSourceStack> command) throws CommandSyntaxException {
        ReplayCommand.requirePermission(command.getSource(), ReplayCommand.METADATA_WRITE_PERMISSION);
        CommandSender sender = command.getSource().getSender();
        MetadataEditorSession session = session(sender);
        if (!session.discard(StringArgumentType.getString(command, "code"))) {
            throw ReplayCommand.syntax("studio.editor.no_proposal");
        }
        Messages.success(sender, "studio.editor.discarded");
        return 1;
    }

    private int stop(CommandContext<CommandSourceStack> command) throws CommandSyntaxException {
        ReplayCommand.requirePermission(command.getSource(), ReplayCommand.METADATA_WRITE_PERMISSION);
        session(command.getSource().getSender()).close();
        return 1;
    }

    private MetadataEditorSession session(CommandSender sender) throws CommandSyntaxException {
        return sessions.of(sender).orElseThrow(() -> ReplayCommand.syntax("studio.editor.none"));
    }

    private static MetadataProposal proposal(
            MetadataEditorSession session, CommandContext<CommandSourceStack> command)
            throws CommandSyntaxException {
        return session.proposal(StringArgumentType.getString(command, "code"))
                .orElseThrow(() -> ReplayCommand.syntax("studio.editor.no_proposal"));
    }

    private void say(CommandSender sender, Component line) {
        ReplayCommand.onMain(plugin, () -> SenderSessions.tell(sender, List.of(line)));
    }

    static List<Component> chat(ReplayId replayId, URI link) {
        return List.of(Messages.line(true, Messages.Kind.SUCCESS, Messages.text("studio.editor.open")
                .append(Component.space())
                .append(Messages.button("studio.editor.link", ClickEvent.openUrl(link.toString()),
                        Messages.text("studio.editor.link.hover", Messages.arg("id", replayId.value()))))
                .append(Component.space())
                .append(Messages.button("studio.session.stop", ClickEvent.runCommand("/replay edit stop"),
                        Messages.text("studio.editor.stop.hover")))));
    }

    /** The console cannot click, so it gets the link as text, which its log then holds. */
    static List<Component> console(ReplayId replayId, URI link) {
        return List.of(
                Messages.english(Messages.text("studio.editor.console.open",
                        Messages.arg("id", replayId.value()), Messages.arg("link", link))),
                Messages.english(Messages.text("studio.editor.console.warning")));
    }

    static Component connected(ReplayId replayId, int browsers, boolean player) {
        return Messages.line(player, Messages.Kind.WARNING, Messages.text("studio.editor.connected",
                Messages.arg("id", replayId.value()), Messages.arg("count", browsers)));
    }

    /** Without the code: whoever confirms is meant to have seen the change in the browser. */
    static Component proposed(ReplayId replayId, boolean player) {
        return Messages.line(player, Messages.Kind.WARNING, Messages.text("studio.editor.proposed",
                Messages.arg("id", replayId.value())));
    }

    /** What a proposal would write, with the way to confirm it. */
    static List<Component> review(ReplayId replayId, MetadataProposal proposal, boolean player) {
        List<Component> lines = new ArrayList<>();
        lines.add(Messages.line(player, Messages.Kind.INFO, Messages.text("studio.editor.review",
                Messages.arg("id", replayId.value()), Messages.arg("revision", proposal.baseRevision()))));
        for (MetadataFieldChange change : proposal.changes()) {
            Component entry = Messages.text("studio.editor.change",
                    Messages.arg("field", change.field()),
                    Messages.arg("before", value(change.before(), "studio.editor.value.unset", player)),
                    Messages.arg("after", value(change.after(), "studio.editor.value.removed", player)));
            lines.add(player ? entry : Messages.english(entry));
        }
        String confirm = "/replay edit confirm " + proposal.code();
        String discard = "/replay edit discard " + proposal.code();
        lines.add(player
                ? Messages.line(true, Messages.Kind.INFO, Component.empty()
                        .append(Messages.button("studio.editor.confirm", ClickEvent.runCommand(confirm),
                                Messages.text("studio.editor.confirm.hover")))
                        .append(Component.space())
                        .append(Messages.button("studio.editor.discard", ClickEvent.runCommand(discard),
                                Messages.text("studio.editor.discard.hover"))))
                : Messages.english(Messages.text("studio.editor.console.review",
                        Messages.arg("confirm", confirm.substring(1)),
                        Messages.arg("discard", discard.substring(1)))));
        return List.copyOf(lines);
    }

    /** Shown as plain text, whatever it holds. The console gets all of it. */
    private static Component value(Optional<String> value, String absentKey, boolean player) {
        if (value.isEmpty()) {
            return Messages.text(absentKey);
        }
        String full = value.get();
        if (!player) {
            return Component.text(full);
        }
        String flat = full.replace('\r', ' ').replace('\n', ' ').replace('§', '?');
        if (flat.length() <= SHOWN_CHARACTERS && flat.equals(full)) {
            return flat.isEmpty() ? Messages.text("studio.editor.value.empty") : Component.text(flat);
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
            return Messages.line(player, Messages.Kind.INFO, Messages.text("studio.editor.ended",
                    Messages.arg("id", session.replayId().value()),
                    Messages.arg("reason", Messages.text(SessionEndKeys.of(end)))));
        }
    }
}
