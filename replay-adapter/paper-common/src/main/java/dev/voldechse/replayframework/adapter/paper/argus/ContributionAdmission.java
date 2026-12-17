package dev.voldechse.replayframework.adapter.paper.argus;

import java.util.Optional;
import java.util.Set;

/**
 * Which packets a plugin may contribute. Everything a viewer's client depends
 * on is left out, and blocks and chunks, which have one source already.
 */
final class ContributionAdmission {

    /** Entities live in a world. */
    private static final Set<String> IN_A_WORLD = Set.of(
            "add_entity", "remove_entities", "move_entity_pos", "move_entity_pos_rot", "move_entity_rot",
            "entity_position_sync", "teleport_entity", "rotate_head", "set_entity_data", "set_equipment",
            "set_passengers", "set_entity_motion", "update_attributes", "animate", "entity_event");

    /** What belongs to no place. */
    private static final Set<String> IN_THE_GLOBAL_TRACK = Set.of(
            "set_player_team", "set_objective", "set_display_objective", "set_score", "reset_score",
            "custom_payload", "system_chat", "set_title_text", "set_subtitle_text", "set_titles_animation",
            "set_action_bar_text", "clear_titles");

    private static final Set<String> ANYWHERE = Set.of(
            "boss_event", "player_info_update", "player_info_remove", "level_particles", "sound",
            "sound_entity", "level_event", "explode");

    private static final String PREFIX = "play.clientbound.minecraft:";

    private ContributionAdmission() {
    }

    /** Why a packet of this type may not be contributed; empty when it may. */
    static Optional<String> refusal(String typeName, boolean global) {
        String name = typeName.startsWith(PREFIX) ? typeName.substring(PREFIX.length()) : typeName;
        if (ANYWHERE.contains(name) || (global ? IN_THE_GLOBAL_TRACK : IN_A_WORLD).contains(name)) {
            return Optional.empty();
        }
        if (IN_A_WORLD.contains(name)) {
            return Optional.of(name + " needs a world or a scene scope");
        }
        if (IN_THE_GLOBAL_TRACK.contains(name)) {
            return Optional.of(name + " needs a recording scope");
        }
        return Optional.of(name + " can not be contributed");
    }
}
