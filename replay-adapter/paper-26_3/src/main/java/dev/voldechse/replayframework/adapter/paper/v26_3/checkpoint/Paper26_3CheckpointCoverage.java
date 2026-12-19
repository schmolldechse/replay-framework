package dev.voldechse.replayframework.adapter.paper.v26_3.checkpoint;

import dev.voldechse.replayframework.adapter.paper.checkpoint.CheckpointCoverage;

/** The checkpoint state the Paper 26.3 snapshot provider generates. */
public final class Paper26_3CheckpointCoverage {

    private Paper26_3CheckpointCoverage() {
    }

    public static final CheckpointCoverage COVERAGE = CheckpointCoverage.of(
            "minecraft:add_entity",
            "minecraft:block_entity_data",
            "minecraft:boss_event",
            "minecraft:game_event",
            "minecraft:initialize_border",
            "minecraft:level_chunk_with_light",
            "minecraft:map_item_data",
            "minecraft:player_info_update",
            "minecraft:projectile_power",
            "minecraft:set_default_spawn_position",
            "minecraft:set_display_objective",
            "minecraft:set_objective",
            "minecraft:set_player_team",
            "minecraft:set_score",
            "minecraft:set_entity_data",
            "minecraft:set_entity_link",
            "minecraft:set_equipment",
            "minecraft:set_passengers",
            "minecraft:set_simulation_distance",
            "minecraft:set_time",
            "minecraft:ticking_state",
            "minecraft:update_attributes",
            "minecraft:update_mob_effect");
}
