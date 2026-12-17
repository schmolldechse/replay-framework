package dev.voldechse.replayframework.adapter.paper.argus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.voldechse.replayframework.adapter.Contributions;
import dev.voldechse.replayframework.api.recording.BlockPosition;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.kyori.adventure.key.Key;
import org.junit.jupiter.api.Test;

class ContributionFeedTest {

    private static final Key WORLD = Key.key("minecraft:overworld");

    private final List<Object> published = new ArrayList<>();
    private String content = "npc";
    private boolean covered = true;

    private ContributionFeed feed(Optional<java.util.function.Supplier<BlockPosition>> position) {
        return new ContributionFeed(new Contributions.Spec(
                1, Optional.of(WORLD), position, Set.of(),
                () -> List.of("add " + content),
                () -> List.of("remove " + content)));
    }

    private void tick(ContributionFeed feed) {
        feed.tick((world, position) -> covered, published::add);
    }

    @Test
    void writesTheContentOnEnteringAndThenItsChanges() {
        ContributionFeed feed = feed(Optional.empty());
        feed.send("early change, part of the state");
        tick(feed);
        feed.send("turn");
        tick(feed);

        assertEquals(List.of("add npc", "turn"), published);
        assertEquals("add npc", feed.state().getFirst().packet());
        assertEquals(1, feed.state().getFirst().source());
    }

    @Test
    void aSceneContributionLeavesWithTheCoverageAndReturnsWhole() {
        ContributionFeed feed = feed(Optional.of(() -> new BlockPosition(0, 64, 0)));
        tick(feed);
        covered = false;
        tick(feed);
        feed.send("unseen");
        tick(feed);

        assertEquals(List.of("add npc", "remove npc"), published);
        assertTrue(feed.state().isEmpty());

        covered = true;
        tick(feed);

        assertEquals(List.of("add npc", "remove npc", "add npc"), published);
    }

    @Test
    void writesWhatIsQueuedBeforeItIsClosed() {
        ContributionFeed feed = feed(Optional.empty());
        tick(feed);
        feed.send("last word");
        feed.leave(published::add);
        feed.leave(published::add);

        assertEquals(List.of("add npc", "last word", "remove npc"), published);
    }

    @Test
    void admitsPacketsByTheTrackTheyGoTo() {
        String prefix = "play.clientbound.minecraft:";
        assertEquals(Optional.empty(), ContributionAdmission.refusal(prefix + "set_score", true));
        assertEquals(Optional.empty(), ContributionAdmission.refusal(prefix + "add_entity", false));
        assertEquals(Optional.empty(), ContributionAdmission.refusal(prefix + "boss_event", true));
        assertTrue(ContributionAdmission.refusal(prefix + "add_entity", true).isPresent());
        assertTrue(ContributionAdmission.refusal(prefix + "set_score", false).isPresent());
        assertTrue(ContributionAdmission.refusal(prefix + "respawn", false).isPresent());
        assertTrue(ContributionAdmission.refusal(prefix + "block_update", false).isPresent());
    }
}
