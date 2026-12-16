package dev.voldechse.replayframework.adapter.paper.playback;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.voldechse.replayframework.adapter.PacketRegistry;
import dev.voldechse.replayframework.adapter.codec.PacketCodec;
import dev.voldechse.replayframework.adapter.paper.channel.PipelineNames;
import dev.voldechse.replayframework.adapter.playback.PlaybackIdentityContext;
import io.netty.channel.Channel;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelOutboundHandlerAdapter;
import io.netty.channel.embedded.EmbeddedChannel;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

/** Every end of a playback removes what the replay added to the viewer's connection. */
class PaperPlaybackBridgeTest {

    private static final String INTERACTIONS = "test-interactions";

    private final EmbeddedChannel channel = channel();
    private final List<String> events = new ArrayList<>();
    private final List<Throwable> reported = new ArrayList<>();
    private ViewerParts.Callbacks callbacks;

    @Test
    void aFailureRemovesWhatTheReplayAddedWhileTheWriterIsStillInstalled() {
        PaperPlaybackBridge bridge = open();
        IllegalStateException failure = new IllegalStateException("boom");

        callbacks.fail(failure);
        channel.runPendingTasks();

        assertEquals(List.of("uninstall-interactions", "detach with writer", "clear-rewriter"), events);
        assertNoReplayHandlers();
        assertEquals(1, reported.size());
        assertSame(failure, reported.getFirst());
        assertThrows(IllegalStateException.class, bridge::resetView);
    }

    @Test
    void closingAfterAFailureRemovesNothingTwice() {
        PaperPlaybackBridge bridge = open();

        callbacks.fail(new IllegalStateException("boom"));
        bridge.close();
        bridge.close();
        channel.runPendingTasks();

        assertEquals(List.of("uninstall-interactions", "detach with writer", "clear-rewriter"), events);
        assertEquals(1, reported.size());
        assertNoReplayHandlers();
    }

    @Test
    void aFailureAfterCloseIsNotReported() {
        PaperPlaybackBridge bridge = open();

        bridge.close();
        callbacks.fail(new IllegalStateException("late"));
        channel.runPendingTasks();

        assertEquals(List.of("uninstall-interactions", "detach with writer", "clear-rewriter"), events);
        assertEquals(List.of(), reported);
        assertNoReplayHandlers();
    }

    @Test
    void nothingIsInstalledAfterThePlaybackEnded() {
        PaperPlaybackBridge bridge = construct();
        bridge.setInteractionHandler(interaction -> {});

        bridge.close();
        channel.runPendingTasks();

        assertNoReplayHandlers();
    }

    @Test
    void theNextPlaybackOfTheConnectionGetsHandlersOfItsOwn() {
        open();
        callbacks.fail(new IllegalStateException("boom"));
        channel.runPendingTasks();
        events.clear();

        open();

        assertFalse(channel.pipeline().get(INTERACTIONS) == null);
    }

    private PaperPlaybackBridge open() {
        PaperPlaybackBridge bridge = construct();
        bridge.setIdentityContext(new PlaybackIdentityContext(UUID.randomUUID(), UUID.randomUUID()));
        bridge.setInteractionHandler(interaction -> {});
        channel.runPendingTasks();
        return bridge;
    }

    private PaperPlaybackBridge construct() {
        ViewResetter resetter = stub(ViewResetter.class, Map.of("detach", arguments -> events.add(
                channel.pipeline().get(PipelineNames.WRITE_ANCHOR) != null
                        ? "detach with writer"
                        : "detach without writer")));
        ViewerRewriter rewriter = stub(ViewerRewriter.class,
                Map.of("clear", arguments -> events.add("clear-rewriter")));
        ViewerParts parts = stub(ViewerParts.class, Map.of(
                "resetter", arguments -> resetter,
                "scene", arguments -> stub(ViewerScene.class, Map.of()),
                "codec", arguments -> stub(PacketCodec.class, Map.of()),
                "rewriter", arguments -> rewriter,
                "installInteractions", arguments -> channel.pipeline().get(INTERACTIONS) != null
                        ? null
                        : channel.pipeline().addBefore(
                                PipelineNames.PACKET_HANDLER, INTERACTIONS, new ChannelInboundHandlerAdapter()),
                "uninstallInteractions", arguments -> {
                    if (channel.pipeline().get(INTERACTIONS) != null) {
                        channel.pipeline().remove(INTERACTIONS);
                        events.add("uninstall-interactions");
                    }
                    return null;
                }));
        PlaybackHooks hooks = new PlaybackHooks() {
            @Override
            public PacketRegistry registry() {
                return PacketRegistry.of(List.of());
            }

            @Override
            public Channel channel(Player viewer) {
                return channel;
            }

            @Override
            public ViewerParts open(Player viewer, Channel connection, ViewerParts.Callbacks offered) {
                callbacks = offered;
                return parts;
            }
        };
        return new PaperPlaybackBridge(
                hooks, stub(Player.class, Map.of("getEntityId", arguments -> 1)), reported::add);
    }

    private void assertNoReplayHandlers() {
        assertEquals(null, channel.pipeline().get(ViewerGate.HANDLER_NAME));
        assertEquals(null, channel.pipeline().get(PipelineNames.WRITE_ANCHOR));
        assertEquals(null, channel.pipeline().get(INTERACTIONS));
    }

    private static EmbeddedChannel channel() {
        EmbeddedChannel channel = new EmbeddedChannel();
        channel.pipeline()
                .addLast(PipelineNames.PREPENDER, new ChannelOutboundHandlerAdapter())
                .addLast(PipelineNames.ENCODER, new ChannelOutboundHandlerAdapter())
                .addLast(PipelineNames.PACKET_HANDLER, new ChannelInboundHandlerAdapter());
        return channel;
    }

    /** An implementation that answers only the named methods; every other one returns null. */
    private static <T> T stub(Class<T> type, Map<String, Function<Object[], Object>> answers) {
        return type.cast(Proxy.newProxyInstance(
                type.getClassLoader(), new Class<?>[] {type}, (proxy, method, arguments) -> {
                    Function<Object[], Object> answer = answers.get(method.getName());
                    Object value = answer == null ? null : answer.apply(arguments);
                    return method.getReturnType() == void.class ? null : value;
                }));
    }
}
