package dev.voldechse.replayframework.studio.command.argument;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import dev.voldechse.replayframework.api.id.RecordingSessionId;
import dev.voldechse.replayframework.api.recording.RecordingSession;
import io.papermc.paper.command.brigadier.argument.ArgumentTypes;
import io.papermc.paper.command.brigadier.argument.CustomArgumentType;
import java.util.Collection;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/** The ID of a recording session; suggests the running ones. */
public final class RecordingSessionArgument implements CustomArgumentType.Converted<RecordingSessionId, UUID> {

    private final Supplier<Collection<RecordingSession>> running;

    public RecordingSessionArgument(Supplier<Collection<RecordingSession>> running) {
        this.running = Objects.requireNonNull(running, "running");
    }

    @Override
    public RecordingSessionId convert(UUID id) {
        return new RecordingSessionId(id);
    }

    @Override
    public ArgumentType<UUID> getNativeType() {
        return ArgumentTypes.uuid();
    }

    @Override
    public <S> CompletableFuture<Suggestions> listSuggestions(CommandContext<S> command, SuggestionsBuilder builder) {
        running.get().forEach(session -> builder.suggest(session.id().value().toString()));
        return builder.buildFuture();
    }
}
