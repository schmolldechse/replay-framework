package dev.voldechse.replayframework.api.metadata.editor;

import dev.voldechse.replayframework.api.remote.RemoteSessionListener;

/** Receives the browsers of an editor and their proposals. */
public interface MetadataEditorListener extends RemoteSessionListener {

    /**
     * A browser has proposed a change. The code is not passed on, because only the person who sees
     * the change in the browser should know it. Calls in quick succession are held back.
     */
    void changeProposed();
}
