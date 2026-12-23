package dev.voldechse.replayframework.core.reading;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.AdapterDescriptor;
import dev.voldechse.replayframework.adapter.content.RecordedScene;
import dev.voldechse.replayframework.adapter.content.StubRecordedContent;
import dev.voldechse.replayframework.adapter.packet.PacketRegistry;
import dev.voldechse.replayframework.adapter.replay.StubReplayPackets;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.recording.BlockPosition;
import dev.voldechse.replayframework.api.replay.IncompatibleReplayException;
import dev.voldechse.replayframework.api.replay.ReplayNotFoundException;
import dev.voldechse.replayframework.api.replay.content.RecordedPlayer;
import dev.voldechse.replayframework.api.replay.content.RecordedReplay;
import dev.voldechse.replayframework.api.replay.content.RecordedSubject;
import dev.voldechse.replayframework.api.replay.content.RecordedWorld;
import dev.voldechse.replayframework.api.replay.content.ReplayMoment;
import dev.voldechse.replayframework.api.replay.content.SubjectState;
import dev.voldechse.replayframework.core.TestAdapter;
import dev.voldechse.replayframework.core.port.ReplayCatalogStub;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.track.TrackId;
import dev.voldechse.replayframework.format.track.subject.Presence;
import dev.voldechse.replayframework.format.track.subject.SubjectSpec;
import dev.voldechse.replayframework.format.track.type.ContainerTrack;
import dev.voldechse.replayframework.format.track.type.GlobalTrack;
import dev.voldechse.replayframework.format.track.type.SubjectTrack;
import dev.voldechse.replayframework.format.track.type.TrackTypes;
import dev.voldechse.replayframework.format.track.type.WorldDimension;
import dev.voldechse.replayframework.format.track.type.WorldTrack;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import net.kyori.adventure.key.Key;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

/** Reads a published replay without a viewer. */
@Timeout(30)
class ReplayOpenerTest {

    private static final String OVERWORLD = "minecraft:overworld";
    private static final Key WORLD = Key.key(OVERWORLD);
    private static final BlockPosition CHEST = new BlockPosition(1, 64, 1);
    private static final UUID ALEX = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final RecordedSubject SUBJECT = RecordedSubject.player(ALEX);
    private static final PacketRegistry REGISTRY = PacketRegistry.of(List.of());

    @TempDir
    Path directory;

    private PublishedReplay published;
    private ReplayOpener opener;

    @BeforeEach
    void publish() throws IOException {
        published = PublishedReplay.publish(
                directory, ReplayId.random(), Duration.ofSeconds(1), TrackTypes.BUILT_IN,
                new PublishedReplay.Track(new GlobalTrack(new TrackId(0)), 1, 100, 900),
                new PublishedReplay.Track(new WorldTrack(new TrackId(1), OVERWORLD,
                        new WorldDimension("minecraft:overworld", -64, 384)), 2, 300, 700),
                new PublishedReplay.Track(new SubjectTrack(new TrackId(2), new SubjectSpec.Player(ALEX, "Alex"),
                        List.of(new Presence(0L, OptionalLong.of(800_000_000L)))), 3, 200, 400, 600),
                new PublishedReplay.Track(new ContainerTrack(new TrackId(3), OVERWORLD), 4, 500));
        opener = published.opener(adapter(0));
    }

    @AfterEach
    void close() {
        published.close();
    }

    @Test
    void answersWithoutAViewer() throws Exception {
        RecordedReplay replay = new ReadableReplay(opener.open(published.id()), Thread::startVirtualThread);

        assertEquals(published.id(), replay.replayId());
        assertEquals(ReplayCatalogStub.STARTED_AT, replay.startedAt());
        assertEquals(Duration.ofSeconds(1), replay.duration());
        assertEquals(List.of(new RecordedWorld(WORLD, "minecraft:overworld", -64, 384)), replay.worlds());
        assertEquals(List.of(SUBJECT), replay.subjects());

        // Each answer counts the frames it was made of: the checkpoint's one and those up to the position.
        ReplayMoment moment = replay.at(Duration.ofMillis(450));
        assertEquals(3, level(join(moment.state(SUBJECT))));
        assertEquals(1, level(join(moment.container(WORLD, CHEST))));
        assertEquals(List.of("2 2"), join(moment.players()).stream().map(RecordedPlayer::name).toList());
        assertEquals(List.of(), join(moment.entities(Key.key("minecraft:the_end"))));

        assertEquals(2, level(join(replay.at(Duration.ofMillis(550)).container(WORLD, CHEST))));
        assertEquals(Optional.empty(), join(replay.at(Duration.ofMillis(900)).state(SUBJECT)), "it had left");
        assertEquals(3, level(join(moment.state(SUBJECT))), "a moment stays where it is");
    }

    @Test
    void aPositionLiesInTheReplay() throws Exception {
        RecordedReplay replay = new ReadableReplay(opener.open(published.id()), Runnable::run);

        assertEquals(Duration.ofSeconds(1), replay.at(Duration.ofHours(1)).position());
        assertThrows(IllegalArgumentException.class, () -> replay.at(Duration.ofMillis(-1)));
    }

    @Test
    void refusesAReplayOfAnAdapterThisServerDoesNotHaveButStillReadsItsTracks() throws Exception {
        ReplayOpener other = published.opener(adapter(1));

        assertThrows(IncompatibleReplayException.class, () -> other.open(published.id()));
        assertThrows(ReplayNotFoundException.class, () -> other.open(ReplayId.random()));

        StoredReplay stored = other.openStored(published.id());
        assertEquals(1, stored.track(new GlobalTrack(new TrackId(0))).segments().size());
        assertThrows(IllegalArgumentException.class,
                () -> stored.track(new ContainerTrack(new TrackId(9), "minecraft:the_end")));
    }

    @Test
    void aDeletedReplayAnswersNothingMore() throws Exception {
        RecordedReplay replay = new ReadableReplay(opener.open(published.id()), Runnable::run);
        ReplayMoment moment = replay.at(Duration.ofMillis(450));
        join(moment.state(SUBJECT));
        assertEquals(Set.of(published.id()), opener.replays());

        opener.drop(ReplayId.random());
        join(moment.state(SUBJECT));
        opener.drop(published.id());

        for (CompletionStage<?> answer : List.of(moment.state(SUBJECT), moment.players(), moment.entities(WORLD),
                moment.container(WORLD, CHEST), replay.at(Duration.ZERO).players())) {
            assertInstanceOf(ReplayNotFoundException.class,
                    assertThrows(CompletionException.class, () -> join(answer)).getCause());
        }
    }

    /** There is no close, so the opener must not keep alive what nobody uses. */
    @Test
    void forgetsAReplayNobodyReadsAnymore() throws Exception {
        assertEquals(1, level(new ReadableReplay(opener.open(published.id()), Runnable::run)
                .at(Duration.ofMillis(100)).state(SUBJECT).toCompletableFuture().join()));

        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20L);
        while (!opener.replays().isEmpty()) {
            assertTrue(System.nanoTime() < deadline, "the opener keeps a replay nobody reads");
            System.gc();
            Thread.sleep(5L);
        }
    }

    private static int level(Optional<SubjectState> state) {
        return state.orElseThrow().aspect(SubjectState.EXPERIENCE).orElseThrow().level();
    }

    private static <T> T join(CompletionStage<T> stage) {
        return stage.toCompletableFuture().orTimeout(20L, TimeUnit.SECONDS).join();
    }

    private static TestAdapter adapter(int protocol) {
        return new TestAdapter(
                new AdapterDescriptor(PublishedReplay.ADAPTER, protocol, 1, StubReplayPackets.NO_NUMBERS), REGISTRY,
                new StubReplayPackets(new CountingContent()));
    }

    /** Says how many frames it was given. */
    private static final class CountingContent extends StubRecordedContent {
        @Override
        public RecordedScene scene(String world, List<RawPacketFrame> global, List<RawPacketFrame> frames) {
            return new RecordedScene(
                    List.of(new RecordedPlayer(ALEX, global.size() + " " + frames.size(), Optional.empty())), List.of());
        }

        @Override
        public Optional<SubjectState> subject(RecordedSubject subject, List<RawPacketFrame> frames) {
            return Optional.of(SubjectState.builder()
                    .put(SubjectState.EXPERIENCE, new SubjectState.Experience(frames.size(), 0.0F, 0)).build());
        }

        @Override
        public Optional<SubjectState> block(BlockPosition position, List<RawPacketFrame> frames) {
            return subject(SUBJECT, frames);
        }
    }
}
