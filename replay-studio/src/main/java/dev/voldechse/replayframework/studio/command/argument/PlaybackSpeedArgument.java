package dev.voldechse.replayframework.studio.command.argument;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import dev.voldechse.replayframework.studio.command.ReplayCommand;
import io.papermc.paper.command.brigadier.argument.CustomArgumentType;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** One of the playback speeds, written as its factor. */
public final class PlaybackSpeedArgument implements CustomArgumentType.Converted<PlaybackSpeed, String> {

    private static final Map<String, PlaybackSpeed> SPEEDS = new LinkedHashMap<>();

    static {
        SPEEDS.put("0.25", PlaybackSpeed.QUARTER);
        SPEEDS.put("0.5", PlaybackSpeed.HALF);
        SPEEDS.put("1", PlaybackSpeed.NORMAL);
        SPEEDS.put("2", PlaybackSpeed.DOUBLE);
        SPEEDS.put("4", PlaybackSpeed.QUADRUPLE);
    }

    @Override
    public PlaybackSpeed convert(String text) throws CommandSyntaxException {
        PlaybackSpeed speed = SPEEDS.get(text);
        if (speed == null) {
            throw ReplayCommand.syntax("replay-studio.playback.speed-unsupported.error");
        }
        return speed;
    }

    @Override
    public ArgumentType<String> getNativeType() {
        return StringArgumentType.word();
    }

    @Override
    public <S> CompletableFuture<Suggestions> listSuggestions(CommandContext<S> command, SuggestionsBuilder builder) {
        SPEEDS.keySet().forEach(builder::suggest);
        return builder.buildFuture();
    }
}
