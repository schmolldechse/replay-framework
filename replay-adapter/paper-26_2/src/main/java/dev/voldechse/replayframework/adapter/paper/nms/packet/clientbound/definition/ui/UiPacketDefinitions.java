package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.ui;

import static dev.voldechse.replayframework.adapter.paper.packet.clientbound.SimplePacketDefinition.viewerEvent;
import static dev.voldechse.replayframework.adapter.paper.packet.clientbound.SimplePacketDefinition.viewerState;

import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import java.util.List;

/** The ui packets of Minecraft 26.2 and what the framework does with each of them. */
public final class UiPacketDefinitions {

    private static final List<ClientboundPacketDefinition<NmsReplayPacketRewriter>> DEFINITIONS =
            List.of(
                    viewerState("clear_titles"),
                    viewerEvent("command_suggestions"),
                    viewerState("commands"),
                    viewerState("container_close"),
                    viewerState("container_set_content"),
                    viewerState("container_set_data"),
                    viewerState("container_set_slot"),
                    viewerState("cooldown"),
                    viewerState("mount_screen_open"),
                    viewerEvent("low_disk_space_warning"),
                    viewerState("merchant_offers"),
                    viewerEvent("open_book"),
                    viewerEvent("open_screen"),
                    viewerEvent("open_sign_editor"),
                    viewerEvent("place_ghost_recipe"),
                    viewerState("recipe_book_add"),
                    viewerState("recipe_book_remove"),
                    viewerState("recipe_book_settings"),
                    viewerEvent("select_advancements_tab"),
                    viewerState("server_data"),
                    viewerEvent("set_action_bar_text"),
                    viewerState("set_cursor_item"),
                    viewerState("set_player_inventory"),
                    viewerState("set_subtitle_text"),
                    viewerState("set_title_text"),
                    viewerState("set_titles_animation"),
                    viewerState("tab_list"),
                    viewerState("update_recipes"),
                    viewerState("server_links"),
                    viewerState("waypoint"),
                    viewerState("clear_dialog"),
                    viewerState("show_dialog"));

    private UiPacketDefinitions() {}

    public static List<ClientboundPacketDefinition<NmsReplayPacketRewriter>> definitions() {
        return DEFINITIONS;
    }
}
