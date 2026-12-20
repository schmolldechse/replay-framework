package dev.voldechse.replayframework.format.track;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The names a person reads for the tracks of a replay, in reports, in the
 * inspector and in diagnostics. A track stores what identifies it (world,
 * subject, entity type) and what a person named it; this class is the one
 * rule that turns those into text.
 *
 * <table>
 * <caption>Names</caption>
 * <tr><th>Track</th><th>Name</th></tr>
 * <tr><td>player</td><td>{@code Steve}</td></tr>
 * <tr><td>entity without a name</td><td>{@code Chest Minecart}, and {@code Chest Minecart 1},
 *     {@code Chest Minecart 2} when the replay has several of a type</td></tr>
 * <tr><td>entity with a name</td><td>{@code Rudi (Chest Minecart)}</td></tr>
 * <tr><td>world</td><td>{@code Overworld}, {@code The Nether}, {@code The End};
 *     other keys such as {@code mymod:caves} stay as they are</td></tr>
 * </table>
 */
public final class TrackNames {

    private static final Map<String, String> WORLDS = Map.of(
            "minecraft:overworld", "Overworld",
            "minecraft:the_nether", "The Nether",
            "minecraft:the_end", "The End");

    private TrackNames() {
    }

    /**
     * The name of every track of one replay, in track order.
     *
     * @param tracks the tracks of one replay
     * @return the name by track ID
     */
    public static Map<Integer, String> of(List<? extends TrackSpec> tracks) {
        Map<String, Integer> unnamedByType = new HashMap<>();
        for (TrackSpec track : tracks) {
            if (isUnnamedEntity(track)) {
                SubjectSpec.Entity entity = (SubjectSpec.Entity) subject(track);
                unnamedByType.merge(entity.type(), 1, Integer::sum);
            }
        }
        Map<String, Integer> counters = new HashMap<>();
        Map<Integer, String> names = new LinkedHashMap<>();
        for (TrackSpec track : tracks) {
            String name = name(track);
            if (isUnnamedEntity(track)) {
                SubjectSpec.Entity entity = (SubjectSpec.Entity) subject(track);
                if (unnamedByType.get(entity.type()) > 1) {
                    name = name + " " + counters.merge(entity.type(), 1, Integer::sum);
                }
            }
            names.put(track.id().value(), name);
        }
        return names;
    }

    /** The name of one track. */
    public static String name(TrackSpec track) {
        return switch (track) {
            case GlobalTrack ignored -> "Global";
            case WorldTrack world -> world(world.world());
            case BlockStateTrack blocks -> world(blocks.world()) + " blocks";
            case SubjectStateTrack subject -> subject(subject.subject());
        };
    }

    private static boolean isUnnamedEntity(TrackSpec track) {
        return track instanceof SubjectStateTrack state
                && state.subject() instanceof SubjectSpec.Entity entity
                && entity.name().isBlank();
    }

    private static SubjectSpec subject(TrackSpec track) {
        if (track instanceof SubjectStateTrack state) {
            return state.subject();
        }
        return null;
    }

    private static String subject(SubjectSpec subject) {
        return switch (subject) {
            case SubjectSpec.Player player -> player.name().isBlank() ? "Player" : player.name();
            case SubjectSpec.Entity entity -> {
                String type = type(entity.type());
                if (entity.name().isBlank()) {
                    yield type;
                }
                yield entity.name() + " (" + type + ")";
            }
        };
    }

    /** The name of a world key. */
    public static String world(String key) {
        String known = WORLDS.get(key);
        if (known != null) {
            return known;
        }
        return key.startsWith("minecraft:") ? title(key.substring("minecraft:".length())) : key;
    }

    /** The name of an entity type: {@code minecraft:chest_minecart} is {@code Chest Minecart}. */
    public static String type(String key) {
        return key.startsWith("minecraft:") ? title(key.substring("minecraft:".length())) : key;
    }

    private static String title(String path) {
        StringBuilder title = new StringBuilder();
        for (String word : path.replace('/', ' ').replace('.', ' ').replace('_', ' ').split(" ")) {
            if (word.isEmpty()) {
                continue;
            }
            if (!title.isEmpty()) {
                title.append(' ');
            }
            title.append(word.substring(0, 1).toUpperCase(Locale.ROOT)).append(word.substring(1));
        }
        return title.toString();
    }
}
