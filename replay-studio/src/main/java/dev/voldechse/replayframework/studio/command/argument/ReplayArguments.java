package dev.voldechse.replayframework.studio.command.argument;

import net.kyori.adventure.text.minimessage.translation.Argument;
import dev.voldechse.replayframework.api.document.DocumentException;
import dev.voldechse.replayframework.api.document.format.json.JsonFormat;
import dev.voldechse.replayframework.api.document.node.Node;
import dev.voldechse.replayframework.api.document.node.StringNode;
import dev.voldechse.replayframework.api.id.RecordingSessionId;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.metadata.ReplayMetadataKey;
import dev.voldechse.replayframework.api.playback.PlaybackSpeed;
import dev.voldechse.replayframework.api.recording.BlockPosition;
import dev.voldechse.replayframework.api.recording.CuboidRegion;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.key.Key;

/** Pure parsers for the Studio command argument boundary. */
public final class ReplayArguments {
    private static final BigDecimal NANOS_PER_SECOND = BigDecimal.valueOf(1_000_000_000L);
    private static final Map<String, PlaybackSpeed> SPEEDS = Map.of(
            "0.25", PlaybackSpeed.QUARTER,
            "0.5", PlaybackSpeed.HALF,
            "1", PlaybackSpeed.NORMAL,
            "2", PlaybackSpeed.DOUBLE,
            "4", PlaybackSpeed.QUADRUPLE);

    private ReplayArguments() {
    }

    public static ReplayId parseReplayId(String raw) {
        Objects.requireNonNull(raw, "raw");
        try {
            return ReplayId.parse(raw);
        } catch (IllegalArgumentException failure) {
            throw new InvalidArgument("replay-studio.common.replay-id-invalid.error");
        }
    }

    public static RecordingSessionId parseRecordingSessionId(String raw) {
        Objects.requireNonNull(raw, "raw");
        try {
            return new RecordingSessionId(UUID.fromString(raw));
        } catch (IllegalArgumentException failure) {
            throw new InvalidArgument("replay-studio.recording.session-id-invalid.error");
        }
    }

    public static PlaybackSpeed parseSpeed(String raw) {
        Objects.requireNonNull(raw, "raw");
        PlaybackSpeed speed = SPEEDS.get(raw);
        if (speed == null) {
            throw new InvalidArgument("replay-studio.playback.speed-unsupported.error");
        }
        return speed;
    }

    public static Duration parseTime(String raw, boolean allowZero) {
        Objects.requireNonNull(raw, "raw");
        if (raw.isBlank() || raw.startsWith("+") || raw.startsWith("-")) {
            throw new InvalidArgument("replay-studio.playback.time-negative.error");
        }

        BigDecimal seconds;
        if (raw.indexOf(':') >= 0) {
            seconds = parseColonTime(raw);
        } else {
            try {
                seconds = new BigDecimal(raw);
            } catch (NumberFormatException failure) {
                throw new InvalidArgument("replay-studio.playback.time-format-invalid.error");
            }
        }

        if (seconds.signum() < 0 || (!allowZero && seconds.signum() == 0)) {
            throw new InvalidArgument("replay-studio.playback.time-not-positive.error");
        }
        try {
            BigDecimal nanos = seconds.multiply(NANOS_PER_SECOND)
                    .setScale(0, RoundingMode.UNNECESSARY);
            return Duration.ofNanos(nanos.longValueExact());
        } catch (ArithmeticException failure) {
            throw new InvalidArgument("replay-studio.playback.time-too-large.error");
        }
    }

    public static Key parseWorldKey(String raw) {
        Objects.requireNonNull(raw, "raw");
        if (raw.isBlank() || !raw.equals(raw.toLowerCase(Locale.ROOT))) {
            throw new InvalidArgument("replay-studio.recording.world-key-invalid.error", Argument.string("world", String.valueOf(raw)));
        }
        try {
            Key key = Key.key(raw);
            if (!raw.contains(":")) {
                throw new InvalidArgument("replay-studio.recording.world-key-invalid.error", Argument.string("world", String.valueOf(raw)));
            }
            return key;
        } catch (IllegalArgumentException failure) {
            throw new InvalidArgument("replay-studio.recording.world-key-invalid.error", Argument.string("world", String.valueOf(raw)));
        }
    }

    public static CuboidRegion parseRegion(
            Key world,
            int minX,
            int minY,
            int minZ,
            int maxX,
            int maxY,
            int maxZ) {
        Objects.requireNonNull(world, "world");
        try {
            return new CuboidRegion(
                    world,
                    new BlockPosition(minX, minY, minZ),
                    new BlockPosition(maxX, maxY, maxZ));
        } catch (IllegalArgumentException failure) {
            throw new InvalidArgument("replay-studio.recording.region-bounds-reversed.error");
        }
    }

    public static Set<UUID> parseParticipantList(String raw) {
        Objects.requireNonNull(raw, "raw");
        if (raw.isBlank()) {
            throw new InvalidArgument("replay-studio.recording.participant-list-invalid.error");
        }
        java.util.LinkedHashSet<UUID> values = new java.util.LinkedHashSet<>();
        for (String token : raw.split(",", -1)) {
            if (token.isBlank()) {
                throw new InvalidArgument("replay-studio.recording.participant-list-invalid.error");
            }
            try {
                values.add(UUID.fromString(token));
            } catch (IllegalArgumentException failure) {
                throw new InvalidArgument("replay-studio.recording.participant-list-invalid.error");
            }
        }
        return Set.copyOf(values);
    }

    public static Object parseMetadataValue(ReplayMetadataKey<?> key, String raw) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(raw, "raw");
        return parseMetadataValueUnchecked(key, raw);
    }

    private static BigDecimal parseColonTime(String raw) {
        String[] parts = raw.split(":", -1);
        if (parts.length != 2 && parts.length != 3) {
            throw new InvalidArgument("replay-studio.playback.time-format-invalid.error");
        }
        try {
            int secondsIndex = parts.length - 1;
            BigDecimal secondsPart = new BigDecimal(parts[secondsIndex]);
            long minutePart;
            long hourPart = 0L;
            if (secondsPart.signum() < 0 || secondsPart.compareTo(BigDecimal.valueOf(60L)) >= 0) {
                throw new InvalidArgument("replay-studio.playback.time-field-out-of-range.error");
            }
            if (parts.length == 2) {
                minutePart = Long.parseLong(parts[0]);
            } else {
                hourPart = Long.parseLong(parts[0]);
                minutePart = Long.parseLong(parts[1]);
            }
            if (hourPart < 0L || minutePart < 0L || minutePart >= 60L) {
                throw new InvalidArgument("replay-studio.playback.time-field-out-of-range.error");
            }
            return BigDecimal.valueOf(hourPart)
                    .multiply(BigDecimal.valueOf(3600L))
                    .add(BigDecimal.valueOf(minutePart).multiply(BigDecimal.valueOf(60L)))
                    .add(secondsPart);
        } catch (NumberFormatException failure) {
            throw new InvalidArgument("replay-studio.playback.time-format-invalid.error");
        }
    }

    /**
     * Reads the command text as JSON; text that is not JSON, such as {@code pvp}, counts as a
     * string, so strings and enum names need no quotes.
     */
    private static Object parseMetadataValueUnchecked(
            ReplayMetadataKey<?> key,
            String raw) {
        Node node;
        try {
            node = JsonFormat.standard().read(raw);
        } catch (DocumentException notJson) {
            node = StringNode.of(raw);
        }
        if (node.isNull()) {
            throw new InvalidArgument("replay-studio.metadata.value-null.error");
        }
        try {
            return key.codec().decode(node);
        } catch (DocumentException invalid) {
            throw new InvalidArgument("replay-studio.metadata.value-wrong-type.error",
                    Argument.string("type", String.valueOf(key.type())), Argument.string("reason", invalid.getMessage()));
        }
    }}
