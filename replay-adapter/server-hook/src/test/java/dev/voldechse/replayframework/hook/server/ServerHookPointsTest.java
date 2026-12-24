package dev.voldechse.replayframework.hook.server;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.voldechse.replayframework.hook.event.ServerEvent;
import dev.voldechse.replayframework.hook.point.Insertion;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class ServerHookPointsTest {

    /** That the server has the places is checked against each version, in the version modules. */
    @Test
    void everyEventIsReportedSomewhere() {
        Set<Class<?>> reported = ServerHookPoints.ALL.stream()
                .filter(point -> point.insertion() instanceof Insertion.Report)
                .map(point -> ((Insertion.Report) point.insertion()).event())
                .collect(Collectors.toSet());

        assertEquals(Set.of(ServerEvent.class.getPermittedSubclasses()), reported);
    }

    @Test
    void noPointIsListedTwice() {
        assertEquals(ServerHookPoints.ALL.size(), Set.copyOf(ServerHookPoints.ALL).size());
    }
}
