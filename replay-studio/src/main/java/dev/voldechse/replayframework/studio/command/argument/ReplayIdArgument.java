package dev.voldechse.replayframework.studio.command.argument;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.query.ReplayQuery;
import dev.voldechse.replayframework.api.recording.RecordingStatus;
import dev.voldechse.replayframework.studio.command.ReplayCommand;
import io.papermc.paper.command.brigadier.argument.ArgumentTypes;
import io.papermc.paper.command.brigadier.argument.CustomArgumentType;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/** The ID of a replay; suggests the newest stored ones. */
public final class ReplayIdArgument implements CustomArgumentType.Converted<ReplayId, UUID> {

    private final Supplier<ReplayCommand.Context> context;

    public ReplayIdArgument(Supplier<ReplayCommand.Context> context) {
        this.context = Objects.requireNonNull(context, "context");
    }

    @Override
    public ReplayId convert(UUID id) {
        return new ReplayId(id);
    }

    @Override
    public ArgumentType<UUID> getNativeType() {
        return ArgumentTypes.uuid();
    }

    @Override
    public <S> CompletableFuture<Suggestions> listSuggestions(CommandContext<S> command, SuggestionsBuilder builder) {
        ReplayCommand.Context runtime = context.get();
        if (runtime == null) {
            return builder.buildFuture();
        }
        ReplayQuery query = ReplayQuery.builder()
                .status(RecordingStatus.AVAILABLE)
                .orderBy(ReplayQuery.SortField.CREATED_AT, ReplayQuery.SortDirection.DESCENDING)
                .limit(50)
                .build();
        return runtime.framework().replays().query(query)
                .handle((page, failure) -> {
                    if (page != null) {
                        page.items().forEach(replay -> builder.suggest(replay.replayId().value().toString()));
                    }
                    return builder.build();
                })
                .toCompletableFuture();
    }
}
