package dev.voldechse.replayframework.core.playback;

import dev.voldechse.replayframework.adapter.PlaybackBridge;
import dev.voldechse.replayframework.adapter.PlaybackEmissionMode;
import dev.voldechse.replayframework.api.contribution.DataPlayback;
import dev.voldechse.replayframework.api.contribution.DataType;
import dev.voldechse.replayframework.api.id.PlaybackSessionId;
import dev.voldechse.replayframework.api.playback.PlaybackContribution;
import dev.voldechse.replayframework.format.RawPacketFrame;
import dev.voldechse.replayframework.format.manifest.ReplayManifest;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;
import net.kyori.adventure.key.Key;

/**
 * Takes the plugins' own data out of the frames of a playback and hands it to
 * their listeners; everything else goes to the adapter's bridge unchanged.
 */
final class ContributionPlaybackBridge extends ForwardingPlaybackBridge {

    private static final Logger LOGGER = Logger.getLogger(ContributionPlaybackBridge.class.getName());

    private final Map<Integer, ReplayManifest.Contribution> contributions = new LinkedHashMap<>();
    private final PlaybackContributions listeners;
    private final PlaybackSessionId sessionId;
    private final UUID viewerId;
    /** The data contributions whose listener has been told something. */
    private final Map<Integer, PlaybackContributions.Listening<?>> told = new ConcurrentHashMap<>();

    ContributionPlaybackBridge(PlaybackBridge delegate, List<ReplayManifest.Contribution> contributions,
            PlaybackContributions listeners, PlaybackSessionId sessionId, UUID viewerId) {
        super(delegate);
        contributions.forEach(contribution -> this.contributions.put(contribution.id(), contribution));
        this.listeners = Objects.requireNonNull(listeners, "listeners");
        this.sessionId = Objects.requireNonNull(sessionId, "sessionId");
        this.viewerId = Objects.requireNonNull(viewerId, "viewerId");
    }

    /** What plugins added to the replay, and why some of it is not played. */
    List<PlaybackContribution> described() {
        return contributions.values().stream()
                .map(contribution -> new PlaybackContribution(
                        Key.key(contribution.key()),
                        contribution.plugin(),
                        contribution.kind() == ReplayManifest.Contribution.Kind.DATA,
                        contribution.kind() == ReplayManifest.Contribution.Kind.DATA
                                ? skipped(contribution)
                                : Optional.empty()))
                .toList();
    }

    private Optional<String> skipped(ReplayManifest.Contribution contribution) {
        return listeners.listening(Key.key(contribution.key()))
                .map(listening -> listening.type().version() < contribution.dataVersion()
                        ? Optional.of("written with version " + contribution.dataVersion()
                                + ", read up to " + listening.type().version())
                        : Optional.<String>empty())
                .orElseGet(() -> Optional.of("no listener"));
    }

    @Override
    public void send(RawPacketFrame frame) {
        if (frame.data()) {
            tell(frame, false);
        } else {
            super.send(frame);
        }
    }

    @Override
    public void sendBatch(List<RawPacketFrame> frames, PlaybackEmissionMode mode) {
        frames.stream()
                .filter(RawPacketFrame::data)
                .forEach(frame -> tell(frame, mode != PlaybackEmissionMode.LIVE));
        super.sendBatch(packets(frames), mode);
    }

    /** A rebuilt view starts from nothing; the checkpoint's states follow. */
    @Override
    public void resetView() {
        super.resetView();
        told.forEach((source, listening) -> state(source, listening, List.of(), Duration.ZERO));
    }

    @Override
    public void close() {
        end();
        super.close();
    }

    @Override
    public void setFailureHandler(Consumer<Throwable> failureHandler) {
        super.setFailureHandler(failure -> {
            end();
            failureHandler.accept(failure);
        });
    }

    @Override
    List<RawPacketFrame> packets(List<RawPacketFrame> frames) {
        return frames.stream().filter(frame -> !frame.data()).toList();
    }

    private void end() {
        Map<Integer, PlaybackContributions.Listening<?>> ending = new LinkedHashMap<>(told);
        told.clear();
        ending.forEach((source, listening) -> run(() -> listening.listener().end(playback(Duration.ZERO))));
    }

    private void tell(RawPacketFrame frame, boolean catchingUp) {
        ReplayManifest.Contribution contribution = contributions.get(frame.source());
        if (contribution == null) {
            return;
        }
        Optional<PlaybackContributions.Listening<?>> listening = listeners.listening(Key.key(contribution.key()));
        if (listening.isEmpty() || listening.get().type().version() < contribution.dataVersion()) {
            return;
        }
        told.put(frame.source(), listening.get());
        deliver(listening.get(), contribution, frame, catchingUp);
    }

    private <T> void deliver(PlaybackContributions.Listening<T> listening,
            ReplayManifest.Contribution contribution, RawPacketFrame frame, boolean catchingUp) {
        DataPlayback playback = playback(Duration.ofNanos(frame.elapsedNanos()));
        try (DataInputStream input =
                new DataInputStream(new ByteArrayInputStream(frame.payload().toByteArray()))) {
            DataType<T> type = listening.type();
            if (frame.packetId() == RawPacketFrame.DATA_STATE) {
                List<T> values = new ArrayList<>();
                for (int count = input.readInt(); count > 0; count--) {
                    byte[] bytes = input.readNBytes(input.readInt());
                    values.add(type.codec().read(
                            new DataInputStream(new ByteArrayInputStream(bytes)), contribution.dataVersion()));
                }
                run(() -> listening.listener().state(playback, values));
            } else {
                T value = type.codec().read(input, contribution.dataVersion());
                run(() -> listening.listener().value(playback, value, catchingUp));
            }
        } catch (IOException | RuntimeException failure) {
            LOGGER.log(Level.WARNING, "Could not read data of " + contribution.key(), failure);
        }
    }

    private <T> void state(int source, PlaybackContributions.Listening<T> listening, List<T> values, Duration at) {
        run(() -> listening.listener().state(playback(at), values));
    }

    /** A failing listener loses its own output, not the playback. */
    private void run(Runnable call) {
        listeners.serverThread().execute(() -> {
            try {
                call.run();
            } catch (RuntimeException failure) {
                LOGGER.log(Level.SEVERE, "A data listener failed", failure);
            }
        });
    }

    private DataPlayback playback(Duration position) {
        return new DataPlayback() {
            @Override
            public PlaybackSessionId sessionId() {
                return sessionId;
            }

            @Override
            public UUID viewerId() {
                return viewerId;
            }

            @Override
            public Duration position() {
                return position;
            }

            @Override
            public UUID clientId(UUID recorded) {
                return delegate().clientId(recorded);
            }

            @Override
            public void send(Object packet) {
                if (!listeners.contributable(packet)) {
                    throw new IllegalArgumentException("packet may not be contributed: " + packet);
                }
                delegate().sendContributed(packet);
            }
        };
    }
}
