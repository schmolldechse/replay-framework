package dev.voldechse.replayframework.studio.command.subcommand;

import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.Component;
import dev.voldechse.replayframework.studio.message.Messages;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import dev.voldechse.replayframework.api.metadata.ReplayMetadata;
import dev.voldechse.replayframework.api.query.ReplayPage;
import dev.voldechse.replayframework.api.query.ReplayQuery;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import dev.voldechse.replayframework.studio.command.ReplayCommand;
import dev.voldechse.replayframework.studio.ui.ReplayBrowser;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.java.JavaPlugin;

/** Implements the public replay catalog list command. */
public final class ReplayListCommand {
    private final JavaPlugin plugin;
    private final Supplier<ReplayCommand.Context> contextSupplier;
    private final Supplier<Optional<ReplayBrowser>> browserSupplier;

    public ReplayListCommand(
            JavaPlugin plugin,
            Supplier<ReplayCommand.Context> contextSupplier) {
        this(plugin, contextSupplier, () -> Optional.empty());
    }

    public ReplayListCommand(
            JavaPlugin plugin,
            Supplier<ReplayCommand.Context> contextSupplier,
            Supplier<Optional<ReplayBrowser>> browserSupplier) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.contextSupplier = Objects.requireNonNull(contextSupplier, "contextSupplier");
        this.browserSupplier = Objects.requireNonNull(browserSupplier, "browserSupplier");
    }

    public LiteralArgumentBuilder<CommandSourceStack> build() {
        return Commands.literal("list")
                .requires(ReplayCommand.permission(ReplayCommand.LIST_PERMISSION))
                .executes(this::execute);
    }

    private int execute(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ReplayCommand.requirePermission(
                context.getSource(), ReplayCommand.LIST_PERMISSION);
        ReplayCommand.Context runtime = ReplayCommand.requireContext(contextSupplier);
        CommandSender sender = context.getSource().getSender();
        if (sender instanceof org.bukkit.entity.Player player) {
            Optional<ReplayBrowser> browser = Optional.ofNullable(browserSupplier.get()).orElse(Optional.empty());
            if (browser.isPresent()) {
                browser.get().open(player);
                return 1;
            }
        }
        ReplayQuery query = ReplayQuery.builder()
                .status(RecordingStatus.AVAILABLE)
                .orderBy(ReplayQuery.SortField.CREATED_AT, ReplayQuery.SortDirection.DESCENDING)
                .build();
        ReplayCommand.complete(
                plugin,
                sender,
                "studio.operation.list",
                runtime.framework().replays().query(query),
                page -> sendPage(sender, page));
        return 1;
    }

    private static void sendPage(CommandSender sender, ReplayPage<ReplayMetadata> page) {
        if (page.items().isEmpty()) {
            Messages.info(sender, "studio.list.empty");
            return;
        }
        Messages.info(sender, "studio.list.header");
        for (ReplayMetadata metadata : page.items()) {
            Component title = Component.text(metadata.title())
                    .clickEvent(ClickEvent.runCommand("/replay info " + metadata.replayId().value()))
                    .hoverEvent(HoverEvent.showText(Messages.text("studio.list.entry.hover")));
            Messages.detail(sender, "studio.list.entry",
                    Messages.arg("id", Messages.id(sender, metadata.replayId().value())),
                    Messages.arg("title", title),
                    Messages.arg("description", metadata.description()));
        }
        if (page.hasNext()) {
            Messages.detail(sender, "studio.list.more");
        }
    }
}
