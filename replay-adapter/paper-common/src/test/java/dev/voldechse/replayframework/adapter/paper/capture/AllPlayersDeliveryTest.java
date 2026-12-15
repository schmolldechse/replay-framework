package dev.voldechse.replayframework.adapter.paper.capture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.Test;

class AllPlayersDeliveryTest {

    private static final UUID ALEX = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    private static final UUID STEVE = UUID.fromString("00000000-0000-0000-0000-00000000000b");
    private static final UUID NOTCH = UUID.fromString("00000000-0000-0000-0000-00000000000c");

    private final Set<UUID> online = ConcurrentHashMap.newKeySet();
    private final AllPlayersDelivery delivery = new AllPlayersDelivery(() -> online);

    @Test
    void anEventIsCompleteOnceEveryOnlinePlayerReceivedIt() {
        online.addAll(Set.of(ALEX, STEVE, NOTCH));

        assertFalse(delivery.received("broadcast", ALEX, 10L));
        assertFalse(delivery.received("broadcast", STEVE, 10L));
        assertTrue(delivery.received("broadcast", NOTCH, 10L));
    }

    @Test
    void aMessageToAGroupIsNeverComplete() {
        online.addAll(Set.of(ALEX, STEVE, NOTCH));

        assertFalse(delivery.received("staff", ALEX, 10L));
        assertFalse(delivery.received("staff", STEVE, 10L));
        assertFalse(delivery.received("staff", ALEX, 11L));
    }

    @Test
    void theOnlyPlayerOnlineCannotMakeAMessageToHimPublic() {
        online.add(ALEX);

        assertFalse(delivery.received("private", ALEX, 10L));
    }

    @Test
    void aMessageToBothPlayersOfATwoPlayerServerIsComplete() {
        online.addAll(Set.of(ALEX, STEVE));

        assertFalse(delivery.received("broadcast", ALEX, 10L));
        assertTrue(delivery.received("broadcast", STEVE, 10L));
    }

    @Test
    void anEventSentTwiceCompletesTwice() {
        online.addAll(Set.of(ALEX, STEVE));

        assertFalse(delivery.received("again", ALEX, 10L));
        assertTrue(delivery.received("again", STEVE, 10L));
        assertFalse(delivery.received("again", ALEX, 10L));
        assertTrue(delivery.received("again", STEVE, 10L));
    }

    @Test
    void oneRecipientReceivingTwiceDoesNotCompleteAnEventForTheOther() {
        online.addAll(Set.of(ALEX, STEVE));

        assertFalse(delivery.received("twice", ALEX, 10L));
        assertFalse(delivery.received("twice", ALEX, 10L));
    }

    @Test
    void aCopyThatArrivesOneTickLaterStillCompletesTheEvent() {
        online.addAll(Set.of(ALEX, STEVE));

        assertFalse(delivery.received("lagging", ALEX, 10L));
        assertTrue(delivery.received("lagging", STEVE, 11L));
    }

    @Test
    void aCopyThatArrivesTwoTicksLaterIsAnEventOfItsOwn() {
        online.addAll(Set.of(ALEX, STEVE));

        assertFalse(delivery.received("late", ALEX, 10L));
        assertFalse(delivery.received("late", STEVE, 12L));
    }

    @Test
    void differentEventsDoNotComplete() {
        online.addAll(Set.of(ALEX, STEVE));

        assertFalse(delivery.received("one", ALEX, 10L));
        assertFalse(delivery.received("two", STEVE, 10L));
    }

    @Test
    void aPlayerWhoLeftNoLongerHasToReceiveTheEvent() {
        online.addAll(Set.of(ALEX, STEVE, NOTCH));

        assertFalse(delivery.received("quit", ALEX, 10L));
        online.remove(NOTCH);
        assertTrue(delivery.received("quit", STEVE, 10L));
    }

    @Test
    void closedEventsAreForgotten() {
        online.addAll(Set.of(ALEX, STEVE));

        delivery.received("a", ALEX, 10L);
        delivery.received("b", ALEX, 10L);
        assertEquals(2, delivery.openEvents());
        delivery.received("c", ALEX, 12L);

        assertEquals(1, delivery.openEvents());
    }
}
