package dev.voldechse.replayframework.core.playback;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.voldechse.replayframework.adapter.PlaybackEmissionMode;
import dev.voldechse.replayframework.adapter.StubPlaybackBridge;
import dev.voldechse.replayframework.api.contribution.DataCodec;
import dev.voldechse.replayframework.api.contribution.DataListener;
import dev.voldechse.replayframework.api.contribution.DataPlayback;
import dev.voldechse.replayframework.api.contribution.DataType;
import dev.voldechse.replayframework.api.id.PlaybackSessionId;
import dev.voldechse.replayframework.api.playback.PlaybackContribution;
import dev.voldechse.replayframework.format.PacketPayload;
import dev.voldechse.replayframework.format.PacketPhase;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import java.io.ByteArrayOutputStream;
import java.io.DataInput;
import java.io.DataOutput;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Executor;
import net.kyori.adventure.key.Key;
import org.junit.jupiter.api.Test;

class ContributionPlaybackBridgeTest {

    private static final DataType<String> ROUND = DataType.of(Key.key("arena:round"), 2, new DataCodec<>() {
        @Override
        public void write(String value, DataOutput output) throws IOException {
            output.writeUTF(value);
        }

        @Override
        public String read(DataInput input, int version) throws IOException {
            return input.readUTF();
        }
    });

    private final List<String> heard = new ArrayList<>();
    private final List<RawPacketFrame> played = new ArrayList<>();
    private boolean listening = true;

    private final PlaybackContributions listeners = new PlaybackContributions() {
        @Override
        public Optional<Listening<?>> listening(Key type) {
            if (!listening) {
                return Optional.empty();
            }
            return Optional.of(new Listening<>(ROUND, new DataListener<String>() {
                @Override
                public void state(DataPlayback playback, List<String> state) {
                    heard.add("state " + state);
                }

                @Override
                public void value(DataPlayback playback, String value, boolean catchingUp) {
                    heard.add(value + (catchingUp ? " (catching up)" : ""));
                }

                @Override
                public void end(DataPlayback playback) {
                    heard.add("end");
                }
            }));
        }

        @Override
        public Executor serverThread() {
            return Runnable::run;
        }

        @Override
        public boolean contributable(Object packet) {
            return false;
        }
    };

    private ContributionPlaybackBridge bridge(int dataVersion) {
        StubPlaybackBridge adapter = new StubPlaybackBridge() {
            @Override
            public void send(RawPacketFrame frame) {
                played.add(frame);
            }

            @Override
            public void sendBatch(List<RawPacketFrame> frames, PlaybackEmissionMode mode) {
                played.addAll(frames);
            }

            @Override
            public void resetView() {
            }

            @Override
            public void close() {
            }

            @Override
            public void setIdentityContext(
                    dev.voldechse.replayframework.adapter.playback.PlaybackIdentityContext context) {
            }
        };
        return new ContributionPlaybackBridge(
                adapter,
                List.of(new ReplayManifest.Contribution(1, "arena:round", "Arena",
                        ReplayManifest.Contribution.Kind.DATA, dataVersion,
                        ReplayManifest.Contribution.Scope.RECORDING)),
                listeners,
                PlaybackSessionId.random(),
                UUID.randomUUID());
    }

    @Test
    void handsDataToTheListenerAndPacketsToTheAdapter() throws IOException {
        ContributionPlaybackBridge bridge = bridge(2);
        RawPacketFrame packet = frame(7, new byte[] {1}, 0);

        bridge.sendBatch(List.of(state("lobby"), packet, value("fight")), PlaybackEmissionMode.RECONSTRUCTION);
        bridge.send(value("end of round"));
        bridge.close();

        assertEquals(List.of("state [lobby]", "fight (catching up)", "end of round", "end"), heard);
        assertEquals(List.of(packet), played);
    }

    @Test
    void forgetsWhatWasShownWhenTheViewIsRebuilt() throws IOException {
        ContributionPlaybackBridge bridge = bridge(2);
        bridge.send(value("fight"));

        bridge.resetView();

        assertEquals(List.of("fight", "state []"), heard);
    }

    @Test
    void skipsWhatNobodyCanReadAndSaysWhy() throws IOException {
        ContributionPlaybackBridge newer = bridge(3);
        newer.send(value("fight"));

        assertEquals(List.of(), heard);
        assertEquals(List.of(), played);
        assertEquals("written with version 3, read up to 2", skipped(newer));
        listening = false;
        assertEquals("no listener", skipped(newer));
    }

    private static String skipped(ContributionPlaybackBridge bridge) {
        PlaybackContribution contribution = bridge.described().getFirst();
        return contribution.skipped().orElseThrow();
    }

    private static RawPacketFrame value(String text) throws IOException {
        return frame(RawPacketFrame.DATA_VALUE, utf(text), 1);
    }

    private static RawPacketFrame state(String text) throws IOException {
        byte[] entry = utf(text);
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream output = new DataOutputStream(bytes)) {
            output.writeInt(1);
            output.writeInt(entry.length);
            output.write(entry);
        }
        return frame(RawPacketFrame.DATA_STATE, bytes.toByteArray(), 1);
    }

    private static byte[] utf(String text) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream output = new DataOutputStream(bytes)) {
            output.writeUTF(text);
        }
        return bytes.toByteArray();
    }

    private static RawPacketFrame frame(int packetId, byte[] payload, int source) {
        return new RawPacketFrame(0L, 0L, 0, PacketPhase.PLAY, packetId, PacketPayload.copyOf(payload),
                Optional.empty(), source);
    }
}
