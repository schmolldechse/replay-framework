package dev.voldechse.replayframework.adapter.playback;

import dev.voldechse.replayframework.adapter.playback.viewer.ViewerInteractions;
import dev.voldechse.replayframework.adapter.playback.viewer.ViewerStream;
import dev.voldechse.replayframework.adapter.playback.viewer.ViewerTicking;
import dev.voldechse.replayframework.adapter.playback.viewer.ViewerWorld;
import java.util.function.Consumer;

/**
 * Adapter boundary for one prepared viewer. Each role is its own interface,
 * so the core depends only on the role it uses and a new feature adds a role
 * instead of growing this one. What the replay recorded is not a matter of the
 * viewer: {@link dev.voldechse.replayframework.adapter.content.RecordedContent}
 * reads it.
 *
 * <ul>
 *   <li>{@link ViewerStream}: frames, what they show, view reset and the outbound
 *       queue;</li>
 *   <li>{@link ViewerWorld}: the recorded world the viewer watches;</li>
 *   <li>{@link ViewerTicking}: the simulation of the viewer's client;</li>
 *   <li>{@link ViewerInteractions}: the viewer's clicks on the replay.</li>
 * </ul>
 */
public interface PlaybackBridge
        extends ViewerStream, ViewerWorld, ViewerTicking, ViewerInteractions {

    /** Binds the bridge to one deterministic, session-local identity map. */
    void setIdentityContext(PlaybackIdentityContext context);

    /** Routes asynchronous adapter failures back into the owning playback session. */
    void setFailureHandler(Consumer<Throwable> failureHandler);

    /** Closes the bridge and removes bridge-owned handlers. Repeated calls are safe. */
    void close();
}
