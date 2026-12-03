package dev.voldechse.replayframework.api.metadata.editor;

import dev.voldechse.replayframework.api.remote.RemoteSessionListener;

/** Told about the browsers of an editor and what they propose. */
public interface MetadataEditorListener extends RemoteSessionListener {

    /**
     * A browser has proposed a change. The code is deliberately not passed
     * on: only whoever sees the change in the browser is meant to know it.
     * Calls in quick succession are held back.
     */
    void changeProposed();
}
