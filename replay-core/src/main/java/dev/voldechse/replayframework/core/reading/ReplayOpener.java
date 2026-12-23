package dev.voldechse.replayframework.core.reading;

import dev.voldechse.replayframework.adapter.AdapterDescriptor;
import dev.voldechse.replayframework.adapter.ReplayAdapter;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.replay.IncompatibleReplayException;
import dev.voldechse.replayframework.api.replay.ReplayCompatibility;
import dev.voldechse.replayframework.core.artifact.ReplayArtifactReader;
import dev.voldechse.replayframework.core.reading.track.TrackOpener;
import dev.voldechse.replayframework.core.replay.CompatibilityCheck;
import dev.voldechse.replayframework.core.replay.removal.LocalReplayData;
import java.io.IOException;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.stream.Collectors;

/**
 * The one way to open a replay for reading. Opening blocks.
 *
 * <p>It remembers what it opened only as long as somebody uses it, to end the
 * reading of a replay that is deleted. Nobody has to give a replay back.</p>
 */
public final class ReplayOpener implements LocalReplayData {

    private final ReplayArtifactReader artifacts;
    private final TrackOpener tracks;
    private final ReplayAdapter adapter;
    /** Guarded by itself. */
    private final Set<ReplayContent> opened = Collections.newSetFromMap(new WeakHashMap<>());

    /**
     * @param artifacts reads published replays
     * @param tracks opens their tracks
     * @param adapter the active adapter, which understands what it recorded
     */
    public ReplayOpener(ReplayArtifactReader artifacts, TrackOpener tracks, ReplayAdapter adapter) {
        this.artifacts = Objects.requireNonNull(artifacts, "artifacts");
        this.tracks = Objects.requireNonNull(tracks, "tracks");
        this.adapter = Objects.requireNonNull(adapter, "adapter");
    }

    /**
     * Opens an available replay whose content this server understands.
     *
     * @throws IncompatibleReplayException when the active adapter cannot read it
     */
    public ReplayContent open(ReplayId replayId) throws IOException {
        StoredReplay replay = openStored(replayId);
        AdapterDescriptor descriptor = Objects.requireNonNull(adapter.descriptor(), "adapter.descriptor");
        ReplayCompatibility compatibility = CompatibilityCheck.of(replay.manifest(), descriptor);
        if (!compatibility.playable()) {
            throw new IncompatibleReplayException(replayId, compatibility);
        }
        MissingEntries missing = new MissingEntries(replayId);
        ReplayContent content = new ReplayContent(
                replay, adapter.read(replay.manifest().numbers(), missing), missing);
        synchronized (opened) {
            opened.add(content);
        }
        return content;
    }

    /** Opens an available replay to read its tracks, whichever adapter recorded it. */
    public StoredReplay openStored(ReplayId replayId) throws IOException {
        return new StoredReplay(artifacts.openVerified(replayId), tracks);
    }

    /** The replays somebody still reads. */
    @Override
    public Collection<ReplayId> replays() {
        return contents().stream().map(ReplayContent::id).collect(Collectors.toSet());
    }

    /** Ends the reading of a deleted replay. */
    @Override
    public void drop(ReplayId replay) {
        contents().stream().filter(content -> content.id().equals(replay)).forEach(ReplayContent::drop);
    }

    private List<ReplayContent> contents() {
        synchronized (opened) {
            return List.copyOf(opened);
        }
    }
}
