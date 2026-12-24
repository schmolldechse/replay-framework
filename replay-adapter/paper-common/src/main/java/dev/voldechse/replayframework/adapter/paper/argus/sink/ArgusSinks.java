package dev.voldechse.replayframework.adapter.paper.argus.sink;

import java.util.Objects;

/**
 * The typed outputs of Argus: one sink per kind of observation. Each
 * observation part receives only its own sink.
 */
public record ArgusSinks(
        GlobalSceneSink globalScene,
        WorldSceneSink worldScene,
        SubjectStateSink subjectState,
        BlockStateSink blockState) {

    public ArgusSinks {
        Objects.requireNonNull(globalScene, "globalScene");
        Objects.requireNonNull(worldScene, "worldScene");
        Objects.requireNonNull(subjectState, "subjectState");
        Objects.requireNonNull(blockState, "blockState");
    }
}
