package dev.voldechse.replayframework.studio.dialog.layout;

import java.util.List;

/** Anything a region can hold. Implement it to add elements of your own. */
@FunctionalInterface
public interface Element {

    /** The rows it takes, from top to bottom. */
    List<Row> rows();
}
