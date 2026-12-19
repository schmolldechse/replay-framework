package dev.voldechse.replayframework.adapter.paper.v26_2;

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
