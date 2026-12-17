package dev.voldechse.replayframework.core.playback;

import dev.voldechse.replayframework.adapter.playback.ObserverAnchor;
import dev.voldechse.replayframework.adapter.IncompatibleAdapterException;
import dev.voldechse.replayframework.adapter.PlaybackBridge;
import dev.voldechse.replayframework.adapter.PlaybackEmissionMode;
import dev.voldechse.replayframework.adapter.playback.PlaybackIdentityContext;
import dev.voldechse.replayframework.adapter.playback.SceneQueries;
import dev.voldechse.replayframework.adapter.playback.StateDecoder;
import dev.voldechse.replayframework.adapter.playback.ViewerInteractions;
import dev.voldechse.replayframework.adapter.playback.ViewerStream;
import dev.voldechse.replayframework.adapter.playback.ViewerWorld;
import dev.voldechse.replayframework.api.playback.RecordedEntity;
import dev.voldechse.replayframework.api.playback.RecordedPlayer;
import dev.voldechse.replayframework.api.playback.RecordedSubject;
import dev.voldechse.replayframework.api.playback.SubjectState;
import dev.voldechse.replayframework.api.recording.BlockPosition;
import dev.voldechse.replayframework.format.RawPacketFrame;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletionStage;
import java.util.function.Consumer;
import net.kyori.adventure.key.Key;
import org.bukkit.inventory.EquipmentSlot;

/** Hands every call to the adapter's bridge; frames pass through {@link #packets}. */
abstract class ForwardingPlaybackBridge implements PlaybackBridge {

    private final PlaybackBridge delegate;

    ForwardingPlaybackBridge(PlaybackBridge delegate) {
        this.delegate = Objects.requireNonNull(delegate, "delegate");
    }

    final PlaybackBridge delegate() {
        return delegate;
    }

    /** The frames of these that the adapter understands. */
    abstract List<RawPacketFrame> packets(List<RawPacketFrame> frames);

    @Override
    public void setIdentityContext(PlaybackIdentityContext context) {
        delegate.setIdentityContext(context);
    }

    @Override
    public void setFailureHandler(Consumer<Throwable> failureHandler) {
        delegate.setFailureHandler(failureHandler);
    }

    @Override
    public void close() {
        delegate.close();
    }

    @Override
    public void sendContributed(Object packet) {
        delegate.sendContributed(packet);
    }

    @Override
    public java.util.UUID clientId(java.util.UUID recorded) {
        return delegate.clientId(recorded);
    }

    @Override
    public void activateReplayIsolation() {
        delegate.activateReplayIsolation();
    }

    @Override
    public void send(RawPacketFrame frame) {
        delegate.send(frame);
    }

    @Override
    public void sendBatch(List<RawPacketFrame> frames, PlaybackEmissionMode mode) {
        delegate.sendBatch(frames, mode);
    }

    @Override
    public void resetView() {
        delegate.resetView();
    }

    @Override
    public CompletionStage<Void> awaitOutboundIdle() {
        return delegate.awaitOutboundIdle();
    }

    @Override
    public void discardQueuedReplayPackets() {
        delegate.discardQueuedReplayPackets();
    }

    @Override
    public int outboundQueueDepth() {
        return delegate.outboundQueueDepth();
    }

    @Override
    public void viewWorld(String recordedWorld) {
        delegate.viewWorld(recordedWorld);
    }

    @Override
    public Optional<String> viewedWorld() {
        return delegate.viewedWorld();
    }

    @Override
    public List<ObserverAnchor> observerAnchors(List<RawPacketFrame> checkpointFrames) {
        return delegate.observerAnchors(packets(checkpointFrames));
    }

    @Override
    public Optional<RecordedEntity> entity(int clientEntityId) {
        return delegate.entity(clientEntityId);
    }

    @Override
    public List<RecordedEntity> entities() {
        return delegate.entities();
    }

    @Override
    public List<RecordedPlayer> recordedPlayers() {
        return delegate.recordedPlayers();
    }

    @Override
    public List<RecordedPlayer> players(List<RawPacketFrame> frames) {
        return delegate.players(packets(frames));
    }

    @Override
    public Optional<SubjectState> decodeState(RecordedSubject subject, List<RawPacketFrame> frames) {
        return delegate.decodeState(subject, packets(frames));
    }

    @Override
    public Optional<SubjectState> decodeBlock(BlockPosition position, List<RawPacketFrame> frames) {
        return delegate.decodeBlock(position, packets(frames));
    }

    @Override
    public void setInteractionHandler(Consumer<EntityInteraction> handler) {
        delegate.setInteractionHandler(handler);
    }

    @Override
    public void setBlockInteractionHandler(Consumer<BlockInteraction> handler) {
        delegate.setBlockInteractionHandler(handler);
    }
}
