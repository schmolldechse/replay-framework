package dev.voldechse.replayframework.adapter.paper.nms.packet.clientbound.definition.connection;

import static dev.voldechse.replayframework.adapter.paper.packet.clientbound.SimplePacketDefinition.configurable;
import static dev.voldechse.replayframework.adapter.paper.packet.clientbound.SimplePacketDefinition.discarded;
import static dev.voldechse.replayframework.adapter.paper.packet.clientbound.SimplePacketDefinition.discardedByView;

import dev.voldechse.replayframework.adapter.paper.nms.playback.rewrite.NmsReplayPacketRewriter;
import dev.voldechse.replayframework.adapter.paper.packet.clientbound.ClientboundPacketDefinition;
import java.util.List;

/** The connection packets of Minecraft 26.2 and what the framework does with each of them. */
public final class ConnectionPacketDefinitions {

    private static final List<ClientboundPacketDefinition<NmsReplayPacketRewriter>> DEFINITIONS =
            List.of(
                    discarded("bundle_delimiter"),
                    discardedByView("chunk_batch_finished"),
                    discardedByView("chunk_batch_start"),
                    discarded("cookie_request"),
                    configurable("custom_payload"),
                    discarded("disconnect"),
                    discarded("keep_alive"),
                    new LoginPacketDefinition(),
                    discarded("ping"),
                    discarded("pong_response"),
                    discarded("resource_pack_pop"),
                    discarded("resource_pack_push"),
                    discarded("start_configuration"),
                    discarded("store_cookie"),
                    new TickingStatePacketDefinition(),
                    discarded("ticking_step"),
                    discarded("transfer"),
                    discarded("custom_report_details"));

    private ConnectionPacketDefinitions() {}

    public static List<ClientboundPacketDefinition<NmsReplayPacketRewriter>> definitions() {
        return DEFINITIONS;
    }
}
