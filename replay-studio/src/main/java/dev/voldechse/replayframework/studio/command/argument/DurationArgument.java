package dev.voldechse.replayframework.studio.command.argument;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.voldechse.replayframework.studio.command.ReplayCommand;
import io.papermc.paper.command.brigadier.argument.CustomArgumentType;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A time as seconds, {@code mm:ss} or {@code hh:mm:ss}. It takes the rest of the line, as a colon
 * ends a single word, so it must be the last argument. */
public final class DurationArgument implements CustomArgumentType.Converted<Duration, String> {

    private static final Pattern CLOCK = Pattern.compile("(?:(\\d{1,9}):)?(\\d{1,9}):(\\d{1,2}(?:\\.\\d{1,9})?)");
    private static final Pattern SECONDS = Pattern.compile("\\d{1,9}(?:\\.\\d{1,9})?");
    private static final BigDecimal SIXTY = BigDecimal.valueOf(60);

    private final boolean zeroAllowed;

    private DurationArgument(boolean zeroAllowed) {
        this.zeroAllowed = zeroAllowed;
    }

    /** A position on a timeline, which may be its start. */
    public static DurationArgument position() {
        return new DurationArgument(true);
    }

    /** A length of time, which must not be zero. */
    public static DurationArgument length() {
        return new DurationArgument(false);
    }

    @Override
    public Duration convert(String text) throws CommandSyntaxException {
        BigDecimal seconds;
        Matcher clock = CLOCK.matcher(text);
        if (SECONDS.matcher(text).matches()) {
            seconds = new BigDecimal(text);
        } else if (clock.matches()) {
            BigDecimal hours = new BigDecimal(clock.group(1) == null ? "0" : clock.group(1));
            BigDecimal minutes = new BigDecimal(clock.group(2));
            BigDecimal rest = new BigDecimal(clock.group(3));
            if (minutes.compareTo(SIXTY) >= 0 || rest.compareTo(SIXTY) >= 0) {
                throw ReplayCommand.syntax("replay-studio.playback.time-field-out-of-range.error");
            }
            seconds = hours.multiply(SIXTY).add(minutes).multiply(SIXTY).add(rest);
        } else {
            throw ReplayCommand.syntax("replay-studio.playback.time-format-invalid.error");
        }
        if (!zeroAllowed && seconds.signum() == 0) {
            throw ReplayCommand.syntax("replay-studio.playback.time-not-positive.error");
        }
        // At most nine digits per field, so the nanoseconds fit a long.
        return Duration.ofNanos(seconds.movePointRight(9).longValueExact());
    }

    @Override
    public ArgumentType<String> getNativeType() {
        return StringArgumentType.greedyString();
    }
}
