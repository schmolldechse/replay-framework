package dev.voldechse.replayframework.hook.server;

import dev.voldechse.replayframework.hook.point.HookPoint;
import java.util.List;
import java.util.stream.Stream;

/** Everything the agent changes in Minecraft 26.2 and 26.3. */
public final class ServerHookPoints {

    public static final List<HookPoint> ALL = Stream.of(SendPoints.ALL, StatePoints.ALL, ObserverPoints.ALL)
            .flatMap(List::stream)
            .toList();

    private ServerHookPoints() {
    }
}
