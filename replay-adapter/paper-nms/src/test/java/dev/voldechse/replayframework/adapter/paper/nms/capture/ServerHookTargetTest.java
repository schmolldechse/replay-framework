package dev.voldechse.replayframework.adapter.paper.nms.capture;

import static org.junit.jupiter.api.Assertions.assertEquals;

import dev.voldechse.replayframework.hook.ServerTargets;
import java.util.List;
import org.junit.jupiter.api.Test;

class ServerHookTargetTest {

    @Test
    void thisServerHasTheMethodsTheAgentHooks() throws Exception {
        assertEquals(List.of(), ServerTargets.missing(getClass().getClassLoader()));
    }
}
