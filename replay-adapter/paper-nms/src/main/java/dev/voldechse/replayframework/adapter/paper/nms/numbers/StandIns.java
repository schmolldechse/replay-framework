package dev.voldechse.replayframework.adapter.paper.nms.numbers;

import java.util.Map;
import java.util.Set;

/**
 * What is shown for an entry that a replay refers to and this server lacks.
 *
 * <p>Where Minecraft needs a value, it is the one Minecraft itself uses when
 * nothing is said. A missing painting is always the smallest one, so that it
 * never covers what hangs or stands beside it. Everything else is left out by
 * {@link MissingEntryFilter}. Every synchronized registry is named here, in one
 * of the two groups.</p>
 */
final class StandIns {

    /** Registries whose entries cannot be left out, and what stands in. */
    static final Map<String, String> SHOWN = Map.ofEntries(
            Map.entry("minecraft:worldgen/biome", "minecraft:plains"),
            Map.entry("minecraft:dimension_type", "minecraft:overworld"),
            Map.entry("minecraft:damage_type", "minecraft:generic"),
            Map.entry("minecraft:chat_type", "minecraft:chat"),
            Map.entry("minecraft:painting_variant", "minecraft:kebab"),
            Map.entry("minecraft:cat_variant", "minecraft:black"),
            Map.entry("minecraft:cat_sound_variant", "minecraft:classic"),
            Map.entry("minecraft:chicken_variant", "minecraft:temperate"),
            Map.entry("minecraft:chicken_sound_variant", "minecraft:classic"),
            Map.entry("minecraft:cow_variant", "minecraft:temperate"),
            Map.entry("minecraft:cow_sound_variant", "minecraft:classic"),
            Map.entry("minecraft:frog_variant", "minecraft:temperate"),
            Map.entry("minecraft:pig_variant", "minecraft:temperate"),
            Map.entry("minecraft:pig_sound_variant", "minecraft:classic"),
            Map.entry("minecraft:wolf_variant", "minecraft:pale"),
            Map.entry("minecraft:wolf_sound_variant", "minecraft:classic"),
            Map.entry("minecraft:zombie_nautilus_variant", "minecraft:temperate"));

    /** Registries whose entries are details of something else, or in no packet a replay shows. */
    static final Set<String> LEFT_OUT = Set.of(
            "minecraft:enchantment",
            "minecraft:trim_pattern",
            "minecraft:trim_material",
            "minecraft:banner_pattern",
            "minecraft:instrument",
            "minecraft:jukebox_song",
            "minecraft:world_clock",
            "minecraft:sulfur_cube_archetype",
            "minecraft:decorated_pot_pattern",
            "minecraft:block_transformer",
            "minecraft:worldgen/block_state_provider",
            "minecraft:dialog",
            "minecraft:timeline",
            "minecraft:test_environment",
            "minecraft:test_instance");

    private StandIns() {
    }
}
