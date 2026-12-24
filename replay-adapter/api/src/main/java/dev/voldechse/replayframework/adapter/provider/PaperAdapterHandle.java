package dev.voldechse.replayframework.adapter.provider;

import dev.voldechse.replayframework.adapter.ReplayAdapter;

/** Selected adapter and its version-specific resources. */
public interface PaperAdapterHandle extends AutoCloseable {

    ReplayAdapter adapter();

    /** Closes owned resources. Repeated calls must be safe. */
    @Override
    void close();
}
