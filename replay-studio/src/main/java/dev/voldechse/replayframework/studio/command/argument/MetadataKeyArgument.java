package dev.voldechse.replayframework.studio.command.argument;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import dev.voldechse.replayframework.api.metadata.ReplayMetadataKey;
import dev.voldechse.replayframework.studio.command.ReplayCommand;
import io.papermc.paper.command.brigadier.argument.ArgumentTypes;
import io.papermc.paper.command.brigadier.argument.CustomArgumentType;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import net.kyori.adventure.key.Key;

/** A metadata key Replay Studio has registered. */
public final class MetadataKeyArgument implements CustomArgumentType.Converted<ReplayMetadataKey<?>, Key> {

    private final Supplier<ReplayCommand.Context> context;

    public MetadataKeyArgument(Supplier<ReplayCommand.Context> context) {
        this.context = Objects.requireNonNull(context, "context");
    }

    @Override
    public ReplayMetadataKey<?> convert(Key key) throws CommandSyntaxException {
        ReplayMetadataKey<?> registered = ReplayCommand.requireContext(context).metadataKeys().get(key.asString());
        if (registered == null) {
            throw ReplayCommand.syntax("replay-studio.metadata.key-not-registered.error");
        }
        return registered;
    }

    @Override
    public ArgumentType<Key> getNativeType() {
        return ArgumentTypes.key();
    }

    @Override
    public <S> CompletableFuture<Suggestions> listSuggestions(CommandContext<S> command, SuggestionsBuilder builder) {
        ReplayCommand.Context runtime = context.get();
        if (runtime != null) {
            runtime.metadataKeys().keySet().forEach(builder::suggest);
        }
        return builder.buildFuture();
    }
}
