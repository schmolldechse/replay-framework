package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.packet.PacketDescriptor.PlaybackScope;
import dev.voldechse.replayframework.adapter.packet.PacketDescriptor;
import dev.voldechse.replayframework.adapter.paper.nms.checkpoint.NmsCheckpointCoverage;
import dev.voldechse.replayframework.adapter.paper.nms.protocol.NmsPacketRegistry;
import dev.voldechse.replayframework.adapter.paper.nms.release.NmsAdapterVersion;
import dev.voldechse.replayframework.adapter.paper.nms.release.PacketFixtures;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.checkpoint.CheckpointRestore;
import dev.voldechse.replayframework.format.PacketPhase;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * Checks the adapter's packet tables as a whole: against the live registry,
 * and against what the framework is meant to do with every packet.
 */
class PacketCoverageTest {

    /** The packets every supported version has. */
    private static final List<ExpectedPacket> PACKETS = List.of(
            ExpectedPacket.control("bundle_delimiter"),
            ExpectedPacket.stateful("add_entity", PlaybackScope.REWRITE_IDENTITIES),
            ExpectedPacket.ephemeral("animate", PlaybackScope.REWRITE_IDENTITIES),
            ExpectedPacket.stateful("award_stats", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.control("block_changed_ack"),
            ExpectedPacket.ephemeral("block_destruction", PlaybackScope.REWRITE_IDENTITIES),
            ExpectedPacket.stateful("block_entity_data", PlaybackScope.SAFE),
            ExpectedPacket.ephemeral("block_event", PlaybackScope.SAFE),
            ExpectedPacket.stateful("block_update", PlaybackScope.SAFE),
            ExpectedPacket.stateful("boss_event", PlaybackScope.REWRITE_IDENTITIES),
            ExpectedPacket.stateful("change_difficulty", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.control("chunk_batch_finished"),
            ExpectedPacket.control("chunk_batch_start"),
            ExpectedPacket.stateful("chunks_biomes", PlaybackScope.SAFE),
            ExpectedPacket.stateful("clear_titles", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.ephemeral("command_suggestions", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.stateful("commands", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.stateful("container_close", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.stateful("container_set_content", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.stateful("container_set_data", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.stateful("container_set_slot", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.control("cookie_request"),
            ExpectedPacket.stateful("cooldown", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.stateful("custom_chat_completions", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.configurable("custom_payload", PlaybackScope.SAFE),
            ExpectedPacket.ephemeral("damage_event", PlaybackScope.REWRITE_IDENTITIES),
            ExpectedPacket.control("debug/block_value"),
            ExpectedPacket.control("debug/chunk_value"),
            ExpectedPacket.control("debug/entity_value"),
            ExpectedPacket.control("debug/event"),
            ExpectedPacket.control("debug_sample"),
            ExpectedPacket.ephemeral("delete_chat", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.control("disconnect"),
            ExpectedPacket.configurable("disguised_chat", PlaybackScope.SAFE),
            ExpectedPacket.ephemeral("entity_event", PlaybackScope.REWRITE_IDENTITIES),
            ExpectedPacket.stateful("entity_position_sync", PlaybackScope.REWRITE_IDENTITIES),
            ExpectedPacket.ephemeral("explode", PlaybackScope.REWRITE_IDENTITIES),
            ExpectedPacket.stateful("forget_level_chunk", PlaybackScope.SAFE),
            ExpectedPacket.stateful("game_event", PlaybackScope.SAFE),
            ExpectedPacket.stateful("game_rule_values", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.control("game_test_highlight_pos"),
            ExpectedPacket.stateful("mount_screen_open", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.ephemeral("hurt_animation", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.stateful("initialize_border", PlaybackScope.SAFE),
            ExpectedPacket.control("keep_alive"),
            ExpectedPacket.stateful("level_chunk_with_light", PlaybackScope.SAFE),
            ExpectedPacket.ephemeral("level_event", PlaybackScope.SAFE),
            ExpectedPacket.ephemeral("level_particles", PlaybackScope.REWRITE_IDENTITIES),
            ExpectedPacket.stateful("light_update", PlaybackScope.SAFE),
            ExpectedPacket.control("login"),
            ExpectedPacket.ephemeral("low_disk_space_warning", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.stateful("map_item_data", PlaybackScope.REWRITE_IDENTITIES),
            ExpectedPacket.stateful("merchant_offers", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.stateful("move_entity_pos", PlaybackScope.REWRITE_IDENTITIES),
            ExpectedPacket.stateful("move_entity_pos_rot", PlaybackScope.REWRITE_IDENTITIES),
            ExpectedPacket.stateful("move_minecart_along_track", PlaybackScope.REWRITE_IDENTITIES),
            ExpectedPacket.stateful("move_entity_rot", PlaybackScope.REWRITE_IDENTITIES),
            ExpectedPacket.ephemeral("move_vehicle", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.ephemeral("open_book", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.ephemeral("open_screen", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.ephemeral("open_sign_editor", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.control("ping"),
            ExpectedPacket.control("pong_response"),
            ExpectedPacket.ephemeral("place_ghost_recipe", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.stateful("player_abilities", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.configurable("player_chat", PlaybackScope.SAFE),
            ExpectedPacket.ephemeral("player_combat_end", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.ephemeral("player_combat_enter", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.ephemeral("player_combat_kill", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.stateful("player_info_remove", PlaybackScope.REWRITE_IDENTITIES),
            ExpectedPacket.stateful("player_info_update", PlaybackScope.REWRITE_IDENTITIES),
            ExpectedPacket.ephemeral("player_look_at", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.stateful("player_position", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.stateful("player_rotation", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.stateful("recipe_book_add", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.stateful("recipe_book_remove", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.stateful("recipe_book_settings", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.stateful("remove_entities", PlaybackScope.REWRITE_IDENTITIES),
            ExpectedPacket.stateful("remove_mob_effect", PlaybackScope.REWRITE_IDENTITIES),
            ExpectedPacket.stateful("reset_score", PlaybackScope.REWRITE_IDENTITIES),
            ExpectedPacket.control("resource_pack_pop"),
            ExpectedPacket.control("resource_pack_push"),
            ExpectedPacket.stateful("respawn", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.stateful("rotate_head", PlaybackScope.REWRITE_IDENTITIES),
            ExpectedPacket.stateful("section_blocks_update", PlaybackScope.SAFE),
            ExpectedPacket.ephemeral("select_advancements_tab", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.stateful("server_data", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.ephemeral("set_action_bar_text", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.stateful("set_border_center", PlaybackScope.SAFE),
            ExpectedPacket.stateful("set_border_lerp_size", PlaybackScope.SAFE),
            ExpectedPacket.stateful("set_border_size", PlaybackScope.SAFE),
            ExpectedPacket.stateful("set_border_warning_delay", PlaybackScope.SAFE),
            ExpectedPacket.stateful("set_border_warning_distance", PlaybackScope.SAFE),
            ExpectedPacket.stateful("set_camera", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.stateful("set_chunk_cache_center", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.stateful("set_chunk_cache_radius", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.stateful("set_cursor_item", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.stateful("set_default_spawn_position", PlaybackScope.SAFE),
            ExpectedPacket.stateful("set_display_objective", PlaybackScope.REWRITE_IDENTITIES),
            ExpectedPacket.stateful("set_entity_data", PlaybackScope.REWRITE_IDENTITIES),
            ExpectedPacket.stateful("set_entity_link", PlaybackScope.REWRITE_IDENTITIES),
            ExpectedPacket.stateful("set_entity_motion", PlaybackScope.REWRITE_IDENTITIES),
            ExpectedPacket.stateful("set_equipment", PlaybackScope.REWRITE_IDENTITIES),
            ExpectedPacket.recipientState("set_experience"),
            ExpectedPacket.recipientState("set_health"),
            ExpectedPacket.stateful("set_held_slot", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.stateful("set_objective", PlaybackScope.REWRITE_IDENTITIES),
            ExpectedPacket.stateful("set_passengers", PlaybackScope.REWRITE_IDENTITIES),
            ExpectedPacket.stateful("set_player_inventory", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.stateful("set_player_team", PlaybackScope.REWRITE_IDENTITIES),
            ExpectedPacket.stateful("set_score", PlaybackScope.REWRITE_IDENTITIES),
            ExpectedPacket.localDistributionStateful("set_simulation_distance"),
            ExpectedPacket.stateful("set_subtitle_text", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.stateful("set_time", PlaybackScope.SAFE),
            ExpectedPacket.stateful("set_title_text", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.stateful("set_titles_animation", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.ephemeral("sound_entity", PlaybackScope.REWRITE_IDENTITIES),
            ExpectedPacket.ephemeral("sound", PlaybackScope.SAFE),
            ExpectedPacket.control("start_configuration"),
            ExpectedPacket.ephemeral("stop_sound", PlaybackScope.SAFE),
            ExpectedPacket.control("store_cookie"),
            ExpectedPacket.configurable("system_chat", PlaybackScope.SAFE),
            ExpectedPacket.stateful("tab_list", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.control("tag_query"),
            ExpectedPacket.ephemeral("take_item_entity", PlaybackScope.REWRITE_IDENTITIES),
            ExpectedPacket.stateful("teleport_entity", PlaybackScope.REWRITE_IDENTITIES),
            ExpectedPacket.control("test_instance_block_status"),
            ExpectedPacket.stateful("ticking_state", PlaybackScope.SAFE),
            ExpectedPacket.control("ticking_step"),
            ExpectedPacket.control("transfer"),
            ExpectedPacket.stateful("update_advancements", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.stateful("update_attributes", PlaybackScope.REWRITE_IDENTITIES),
            ExpectedPacket.stateful("update_mob_effect", PlaybackScope.REWRITE_IDENTITIES),
            ExpectedPacket.stateful("update_recipes", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.stateful("update_tags", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.stateful("projectile_power", PlaybackScope.REWRITE_IDENTITIES),
            ExpectedPacket.control("custom_report_details"),
            ExpectedPacket.stateful("server_links", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.stateful("waypoint", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.stateful("clear_dialog", PlaybackScope.VIEWER_LOCAL),
            ExpectedPacket.stateful("show_dialog", PlaybackScope.VIEWER_LOCAL));

    private static final Map<String, ExpectedPacket> EXPECTED_BY_TYPE =
            Stream.concat(PACKETS.stream(), PacketFixtures.ADDED_PACKETS.stream())
                    .collect(Collectors.toUnmodifiableMap(ExpectedPacket::typeName, Function.identity()));

    @Test
    void theTablesTreatEveryPacketOfTheServerAsExpected() {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();

        var catalog = NmsClientboundPacketCatalog.catalog();
        // Fails when the tables and the server do not have the same packets.
        var registry = NmsPacketRegistry.discover(new NmsAdapterVersion());
        assertEquals(EXPECTED_BY_TYPE.keySet(), catalog.definitions().stream()
                .map(definition -> definition.typeName())
                .collect(Collectors.toUnmodifiableSet()));

        for (var descriptor : registry.descriptors()) {
            if (descriptor.phase() != PacketPhase.PLAY) {
                continue;
            }

            ExpectedPacket expected = EXPECTED_BY_TYPE.get(descriptor.typeName());
            var definition = catalog.require(descriptor.typeName());
            if (definition.checkpointRestore() == CheckpointRestore.SNAPSHOT) {
                assertTrue(definition.checkpointFamily().isPresent(),
                        "checkpoint family missing for " + descriptor.typeName());
                assertTrue(NmsCheckpointCoverage.COVERAGE.generates(definition.identifier()),
                        "checkpoint generator missing for " + descriptor.typeName());
            } else {
                assertTrue(definition.checkpointFamily().isEmpty(),
                        "delta-only checkpoint packet declares a family: " + descriptor.typeName());
            }

            assertEquals(expected.disposition(), descriptor.disposition(), descriptor.typeName());
            assertEquals(expected.capturedFromTraffic(), descriptor.capturedFromTraffic(), descriptor.typeName());
            assertEquals(expected.replayable(), descriptor.replayable(), descriptor.typeName());
            assertEquals(expected.checkpointRelevant(), descriptor.checkpointRelevant(), descriptor.typeName());
            assertEquals(expected.playbackScope(), descriptor.playbackScope(), descriptor.typeName());
        }

        List<String> nonCheckpointPacketsWithCheckpointFamily = registry.descriptors().stream()
                .filter(descriptor -> descriptor.phase() == PacketPhase.PLAY)
                .filter(descriptor -> !descriptor.checkpointRelevant())
                .filter(descriptor -> catalog.require(descriptor.typeName())
                        .checkpointFamily().isPresent())
                .map(PacketDescriptor::typeName)
                .toList();
        assertTrue(nonCheckpointPacketsWithCheckpointFamily.isEmpty(),
                "non-checkpoint packets must not declare checkpoint families: "
                        + nonCheckpointPacketsWithCheckpointFamily);
    }
}
