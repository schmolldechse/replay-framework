package dev.voldechse.replayframework.studio.command.subcommand;

import dev.voldechse.replayframework.studio.message.StudioArguments;
import net.kyori.adventure.text.minimessage.translation.Argument;
import net.kyori.adventure.text.Component;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import dev.voldechse.replayframework.api.metadata.ReplayMetadata;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.studio.command.ReplayCommand;
import dev.voldechse.replayframework.studio.permission.StudioPermission;
import dev.voldechse.replayframework.studio.command.argument.ReplayIdArgument;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.java.JavaPlugin;

/** Shows the details of a replay. Metadata values are only shown with the permission to read them. */
public final class ReplayInfoCommand {
    private final JavaPlugin plugin;
    private final Supplier<ReplayCommand.Context> contextSupplier;
    private final ReplayIdArgument replays;

    public ReplayInfoCommand(
            JavaPlugin plugin,
            Supplier<ReplayCommand.Context> contextSupplier,
            ReplayIdArgument replays) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.contextSupplier = Objects.requireNonNull(contextSupplier, "contextSupplier");
        this.replays = Objects.requireNonNull(replays, "replays");
    }

    public LiteralArgumentBuilder<CommandSourceStack> build() {
        return Commands.literal("info")
                .requires(ReplayCommand.permission(StudioPermission.LIST))
                .then(Commands.argument("replay", replays)
                        .executes(this::execute));
    }

    private int execute(CommandContext<CommandSourceStack> context)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ReplayCommand.Context runtime = ReplayCommand.requireContext(contextSupplier);
        ReplayId replayId = context.getArgument("replay", ReplayId.class);
        CommandSender sender = context.getSource().getSender();
        ReplayCommand.complete(
                plugin,
                sender,
                "replay-studio.info.load-failed.error",
                runtime.framework().replays().find(replayId),
                result -> sendResult(sender, replayId, result));
        return 1;
    }

    private static void sendResult(
            CommandSender sender,
            ReplayId replayId,
            Optional<ReplayMetadata> result) {
        if (result.isEmpty()) {
            sender.sendMessage(Component.translatable("replay-studio.common.replay-not-found.error",
                    StudioArguments.id("id", sender, replayId.value())));
            return;
        }
        ReplayMetadata metadata = result.get();
        sender.sendMessage(Component.translatable("replay-studio.info.replay-summary.message",
                Argument.string("title", metadata.title()),
                StudioArguments.id("id", sender, metadata.replayId().value())));
        sender.sendMessage(Component.translatable("replay-studio.info.description.message",
                Argument.string("value", metadata.description())));
        sender.sendMessage(Component.translatable("replay-studio.info.metadata-revision.message",
                Argument.string("value", String.valueOf(metadata.revision()))));
        if (!metadata.values().isEmpty() && StudioPermission.METADATA_READ.heldBy(sender)) {
            sender.sendMessage(Component.translatable("replay-studio.info.metadata-values.message",
                    Argument.string("value", String.valueOf(metadata.values()))));
        }
    }
}
