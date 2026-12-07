package dev.voldechse.replayframework.studio.command.subcommand;

import dev.voldechse.replayframework.studio.message.StudioArguments;
import net.kyori.adventure.text.minimessage.translation.Argument;
import net.kyori.adventure.text.Component;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.metadata.MetadataMutation;
import dev.voldechse.replayframework.api.metadata.MetadataRevision;
import dev.voldechse.replayframework.api.metadata.ReplayMetadata;
import dev.voldechse.replayframework.api.document.io.Documents;
import dev.voldechse.replayframework.api.metadata.ReplayMetadataKey;
import dev.voldechse.replayframework.api.metadata.ReplayMetadataService;
import dev.voldechse.replayframework.studio.command.ReplayCommand;
import dev.voldechse.replayframework.studio.command.argument.ReplayArguments;
import dev.voldechse.replayframework.studio.command.argument.ReplaySuggestions;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.java.JavaPlugin;

/** Implements typed Studio metadata reads, mutations and history output. */
public final class ReplayMetadataCommands {
    private final JavaPlugin plugin;
    private final Supplier<ReplayCommand.Context> contextSupplier;
    private final ReplaySuggestions suggestions;

    public ReplayMetadataCommands(
            JavaPlugin plugin,
            Supplier<ReplayCommand.Context> contextSupplier,
            ReplaySuggestions suggestions) {
        this.plugin = Objects.requireNonNull(plugin, "plugin");
        this.contextSupplier = Objects.requireNonNull(contextSupplier, "contextSupplier");
        this.suggestions = Objects.requireNonNull(suggestions, "suggestions");
    }

    public LiteralArgumentBuilder<CommandSourceStack> build() {
        return Commands.literal("metadata")
                .then(buildGet())
                .then(buildHistory())
                .then(buildMutation("set", true))
                .then(buildMutation("remove", false));
    }

    private LiteralArgumentBuilder<CommandSourceStack> buildGet() {
        return Commands.literal("get")
                .requires(ReplayCommand.permission(ReplayCommand.METADATA_READ_PERMISSION))
                .then(Commands.argument("replay", StringArgumentType.word())
                        .suggests(suggestions.replayIds())
                        .executes(this::executeGetAll)
                        .then(Commands.argument("key", StringArgumentType.word())
                                .suggests(suggestions.metadataKeys())
                                .executes(this::executeGetKey)));
    }

    private LiteralArgumentBuilder<CommandSourceStack> buildHistory() {
        return Commands.literal("history")
                .requires(ReplayCommand.permission(ReplayCommand.METADATA_READ_PERMISSION))
                .then(Commands.argument("replay", StringArgumentType.word())
                        .suggests(suggestions.replayIds())
                        .executes(this::executeHistory));
    }

    private LiteralArgumentBuilder<CommandSourceStack> buildMutation(
            String literal,
            boolean setValue) {
        var key = Commands.argument("key", StringArgumentType.word())
                .suggests(suggestions.metadataKeys());
        if (setValue) {
            key.then(Commands.argument("value", StringArgumentType.greedyString())
                    .executes(command -> executeMutation(command, true)));
        } else {
            key.executes(command -> executeMutation(command, false));
        }
        return Commands.literal(literal)
                .requires(ReplayCommand.permission(ReplayCommand.METADATA_WRITE_PERMISSION))
                .then(Commands.argument("replay", StringArgumentType.word())
                        .suggests(suggestions.replayIds())
                        .then(key));
    }

    private int executeGetAll(CommandContext<CommandSourceStack> command)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ReplayCommand.Context runtime = ReplayCommand.requireContext(contextSupplier);
        ReplayId replayId = parseReplayId(command);
        CommandSender sender = command.getSource().getSender();
        ReplayCommand.complete(
                plugin,
                sender,
                "replay-studio.metadata.read-failed.error",
                runtime.framework().metadata().get(replayId),
                metadata -> sendMetadata(sender, metadata));
        return 1;
    }

    private int executeGetKey(CommandContext<CommandSourceStack> command)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ReplayCommand.Context runtime = ReplayCommand.requireContext(contextSupplier);
        ReplayId replayId = parseReplayId(command);
        ReplayMetadataKey<?> key = resolveKey(runtime.metadataKeys(), command);
        CommandSender sender = command.getSource().getSender();
        ReplayCommand.complete(
                plugin,
                sender,
                "replay-studio.metadata.read-failed.error",
                runtime.framework().metadata().get(replayId),
                metadata -> sendKey(sender, metadata, key));
        return 1;
    }

    private int executeHistory(CommandContext<CommandSourceStack> command)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ReplayCommand.Context runtime = ReplayCommand.requireContext(contextSupplier);
        ReplayId replayId = parseReplayId(command);
        CommandSender sender = command.getSource().getSender();
        ReplayCommand.complete(
                plugin,
                sender,
                "replay-studio.metadata.read-failed.error",
                runtime.framework().metadata().history(replayId),
                revisions -> sendHistory(sender, revisions));
        return 1;
    }

    private int executeMutation(
            CommandContext<CommandSourceStack> command,
            boolean setValue) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ReplayCommand.Context runtime = ReplayCommand.requireContext(contextSupplier);
        ReplayId replayId = parseReplayId(command);
        ReplayMetadataKey<?> key = resolveKey(runtime.metadataKeys(), command);
        Object parsedValue = null;
        if (setValue) {
            String value = StringArgumentType.getString(command, "value");
            try {
                parsedValue = ReplayArguments.parseMetadataValue(key, value);
            } catch (IllegalArgumentException failure) {
                throw ReplayCommand.syntax(failure);
            }
        }
        Object finalParsedValue = parsedValue;
        ReplayMetadataService metadataService = runtime.framework().metadata();
        java.util.concurrent.CompletionStage<ReplayMetadata> operation = metadataService
                .get(replayId)
                .thenCompose(current -> {
                    MetadataMutation mutation = setValue
                            ? setMutation(replayId, current.revision(), key, finalParsedValue)
                            : removeMutation(replayId, current.revision(), key);
                    return metadataService.apply(mutation);
                });
        ReplayCommand.complete(
                plugin,
                command.getSource().getSender(),
                "replay-studio.metadata.write-failed.error",
                operation,
                result -> command.getSource().getSender().sendMessage(Component.translatable("replay-studio.metadata.revision-saved.message",
                        Argument.string("revision", String.valueOf(result.revision())))));
        return 1;
    }

    private static ReplayId parseReplayId(CommandContext<CommandSourceStack> command)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        try {
            return ReplayArguments.parseReplayId(
                    StringArgumentType.getString(command, "replay"));
        } catch (IllegalArgumentException failure) {
            throw ReplayCommand.syntax(failure);
        }
    }

    private static ReplayMetadataKey<?> resolveKey(
            Map<String, ReplayMetadataKey<?>> keys,
            CommandContext<CommandSourceStack> command)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        String raw = StringArgumentType.getString(command, "key").toLowerCase(Locale.ROOT);
        ReplayMetadataKey<?> key = keys.get(raw);
        if (key == null) {
            throw ReplayCommand.syntax("replay-studio.metadata.key-not-registered.error");
        }
        return key;
    }

    private static void sendMetadata(CommandSender sender, ReplayMetadata metadata) {
        sender.sendMessage(Component.translatable("replay-studio.metadata.replay-summary.message",
                Argument.string("title", metadata.title()),
                StudioArguments.id("id", sender, metadata.replayId().value())));
        sender.sendMessage(Component.translatable("replay-studio.info.description.message",
                Argument.string("value", metadata.description())));
        sender.sendMessage(Component.translatable("replay-studio.info.metadata-revision.message",
                Argument.string("value", String.valueOf(metadata.revision()))));
        sender.sendMessage(Component.translatable("replay-studio.info.metadata-values.message",
                Argument.string("value", String.valueOf(metadata.values()))));
    }

    private static void sendKey(
            CommandSender sender,
            ReplayMetadata metadata,
            ReplayMetadataKey<?> key) {
        Optional<?> value = metadata.value(key);
        if (value.isEmpty()) {
            sender.sendMessage(Component.translatable("replay-studio.metadata.key-not-set.message",
                    Argument.string("key", key.key().asString())));
            return;
        }
        sender.sendMessage(Component.translatable("replay-studio.metadata.key-value.message",
                Argument.string("key", key.key().asString()),
                Argument.string("value", String.valueOf(encodeValue(key, value.get())))));
    }

    private static void sendHistory(CommandSender sender, List<MetadataRevision> revisions) {
        if (revisions.isEmpty()) {
            sender.sendMessage(Component.translatable("replay-studio.metadata.history-empty.message"));
            return;
        }
        for (MetadataRevision revision : revisions) {
            sender.sendMessage(Component.translatable("replay-studio.metadata.history-entry.message",
                    Argument.string("revision", String.valueOf(revision.revision())),
                    Argument.string("time", String.valueOf(revision.timestamp())),
                    Argument.string("operation", String.valueOf(revision.operation())),
                    Argument.string("value", String.valueOf(revision.snapshot().values()))));
        }
    }

    private static MetadataMutation setMutation(
            ReplayId replayId,
            long revision,
            ReplayMetadataKey<?> rawKey,
            Object value) {
        return setMutationUnchecked(replayId, revision, rawKey, value);
    }

    @SuppressWarnings("unchecked")
    private static <T> MetadataMutation setMutationUnchecked(
            ReplayId replayId,
            long revision,
            ReplayMetadataKey<?> rawKey,
            Object value) {
        ReplayMetadataKey<T> key = (ReplayMetadataKey<T>) rawKey;
        return MetadataMutation.builder(replayId)
                .expectedRevision(revision)
                .put(key, (T) value)
                .build();
    }

    private static String encodeValue(ReplayMetadataKey<?> rawKey, Object value) {
        return encodeValueUnchecked(rawKey, value);
    }

    @SuppressWarnings("unchecked")
    private static <T> String encodeValueUnchecked(
            ReplayMetadataKey<?> rawKey,
            Object value) {
        ReplayMetadataKey<T> key = (ReplayMetadataKey<T>) rawKey;
        return Documents.toJson(key.codec().encode((T) value));
    }

    private static MetadataMutation removeMutation(
            ReplayId replayId,
            long revision,
            ReplayMetadataKey<?> key) {
        return MetadataMutation.builder(replayId)
                .expectedRevision(revision)
                .remove(key)
                .build();
    }
}
