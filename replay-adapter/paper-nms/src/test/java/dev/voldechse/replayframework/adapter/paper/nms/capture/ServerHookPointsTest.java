package dev.voldechse.replayframework.adapter.paper.nms.capture;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.voldechse.replayframework.hook.server.HookPointCheck;
import java.util.List;
import org.junit.jupiter.api.Test;

class ServerHookPointsTest {

    @Test
    void thisServerHasTheMethodsTheAgentHooks() throws Exception {
        assertEquals(List.of(), HookPointCheck.missing(getClass().getClassLoader()));
    }
}
