package dev.voldechse.replayframework.core.inspect.remote;

import dev.voldechse.replayframework.api.diagnostics.inspect.PacketInspection;
import dev.voldechse.replayframework.api.diagnostics.inspect.remote.RemoteInspectionEnd;
import dev.voldechse.replayframework.api.diagnostics.inspect.remote.RemoteInspectionListener;
import dev.voldechse.replayframework.api.diagnostics.inspect.remote.RemoteInspectionSession;
import dev.voldechse.replayframework.api.id.ReplayId;
import java.io.IOException;
import java.net.URI;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * One inspection read by browsers: the handshake with each, their requests
 * and the end of the session. A browser counts only once it has sent a
 * message that opens with the key; before that it neither is announced nor
 * keeps the session alive.
 */
final class RelayInspectionSession implements RemoteInspectionSession, RelayConnector.Events {

    /** Most requests of one browser answered at a time. */
    static final int MAX_PENDING = 16;

    private static final System.Logger LOGGER = System.getLogger(RelayInspectionSession.class.getName());
    private static final int MAX_REQUEST_BYTES = 256 * 1024;
    private static final int MAX_FRAME_BYTES = 4 * 1024 * 1024;

    private final ReplayId replayId;
    private final PacketInspection inspection;
    private final RemoteInspectionListener listener;
    private final LifetimePolicy lifetime;
    private final ScheduledExecutorService timer;
    private final Executor callbacks;
    private final Consumer<RelayInspectionSession> released;
    private final SecureRandom random = new SecureRandom();
    private final byte[] key = new byte[SecureChannel.KEY_BYTES];
    private final Map<Integer, Browser> browsers = new HashMap<>();
    private final CompletableFuture<RemoteInspectionEnd> ended = new CompletableFuture<>();
    private RelayConnector.Connection connection;
    private URI link;
    private ScheduledFuture<?> expiry;
    private int generation;
    private int connections;
    private int packetsOpened;
    private boolean over;

    private static final class Browser {
        private SecureChannel channel;
        private boolean proven;
        private int pending;
    }

    RelayInspectionSession(
            ReplayId replayId,
            PacketInspection inspection,
            RemoteInspectionListener listener,
            LifetimePolicy lifetime,
            ScheduledExecutorService timer,
            Executor callbacks,
            Consumer<RelayInspectionSession> released) {
        this.replayId = Objects.requireNonNull(replayId, "replayId");
        this.inspection = Objects.requireNonNull(inspection, "inspection");
        this.listener = Objects.requireNonNull(listener, "listener");
        this.lifetime = Objects.requireNonNull(lifetime, "lifetime");
        this.timer = Objects.requireNonNull(timer, "timer");
        this.callbacks = Objects.requireNonNull(callbacks, "callbacks");
        this.released = Objects.requireNonNull(released, "released");
        random.nextBytes(key);
    }

    /** Takes the connection of the session and starts waiting for browsers. */
    synchronized void attach(RelayConnector.Connection opened, URI viewer) {
        this.connection = Objects.requireNonNull(opened, "connection");
        String base = viewer.toString();
        this.link = URI.create(base + (base.endsWith("/") ? "" : "/") + "#/i/" + opened.session()
                + "?k=" + Base64.getUrlEncoder().withoutPadding().encodeToString(key));
        arm();
    }

    @Override
    public ReplayId replayId() {
        return replayId;
    }

    @Override
    public synchronized URI link() {
        return link;
    }

    @Override
    public CompletionStage<RemoteInspectionEnd> ended() {
        return ended.minimalCompletionStage();
    }

    @Override
    public void close() {
        end(RemoteInspectionEnd.Reason.STOPPED);
    }

    @Override
    public synchronized void joined(int browser) {
        if (!over) {
            browsers.put(browser, new Browser());
        }
    }

    @Override
    public synchronized void received(int number, byte[] frame) {
        Browser browser = browsers.get(number);
        if (over || browser == null) {
            return;
        }
        try {
            if (browser.channel == null) {
                greet(number, browser, SecureChannel.readSalt(frame, SecureChannel.HELLO));
                return;
            }
            InspectorProtocol.Request request = InspectorProtocol.read(browser.channel.open(frame));
            boolean first = !browser.proven;
            if (first) {
                browser.proven = true;
                connections++;
                announce(proven());
            }
            arm();
            if (browser.pending >= MAX_PENDING) {
                throw new IOException("too many requests at once");
            }
            answer(number, browser, request);
        } catch (IOException exception) {
            LOGGER.log(System.Logger.Level.DEBUG, "closing a browser of an inspection: " + exception.getMessage());
            connection.disconnect(number);
            forget(number);
        }
    }

    @Override
    public synchronized void left(int browser) {
        forget(browser);
    }

    @Override
    public void lost() {
        end(RemoteInspectionEnd.Reason.RELAY_LOST);
    }

    /** Ends the session once; later calls change nothing. */
    synchronized void end(RemoteInspectionEnd.Reason reason) {
        if (over) {
            return;
        }
        over = true;
        disarm();
        if (reason != RemoteInspectionEnd.Reason.RELAY_LOST) {
            browsers.forEach((number, browser) -> {
                if (browser.proven) {
                    send(number, browser, InspectorProtocol.ended(reason.name()));
                }
            });
        }
        browsers.clear();
        RemoteInspectionEnd result = new RemoteInspectionEnd(reason, connections, packetsOpened);
        CompletionStage<Void> leaving = connection == null
                ? CompletableFuture.completedFuture(null)
                : connection.close();
        inspection.close();
        released.accept(this);
        leaving.whenComplete((left, failure) -> ended.complete(result));
    }

    @Override
    public String toString() {
        return "RemoteInspectionSession[" + replayId.value() + "]";
    }

    private void greet(int number, Browser browser, byte[] browserSalt) {
        byte[] serverSalt = new byte[SecureChannel.SALT_BYTES];
        random.nextBytes(serverSalt);
        browser.channel = SecureChannel.create(
                key, connection.session(), browserSalt, serverSalt, SecureChannel.Role.SERVER, MAX_REQUEST_BYTES);
        connection.send(number, SecureChannel.saltFrame(SecureChannel.WELCOME, serverSalt));
    }

    private void answer(int number, Browser browser, InspectorProtocol.Request request) {
        switch (request) {
            case InspectorProtocol.Request.Overview overview ->
                    send(number, browser, InspectorProtocol.overview(overview.request(), inspection.overview()));
            case InspectorProtocol.Request.Packets packets -> await(number, browser, packets.request(),
                    () -> inspection.packets(packets.query()),
                    page -> InspectorProtocol.page(packets.request(), page), false);
            case InspectorProtocol.Request.Packet packet -> await(number, browser, packet.request(),
                    () -> inspection.packet(packet.ref()),
                    detail -> InspectorProtocol.detail(packet.request(), detail), true);
        }
    }

    private <T> void await(
            int number,
            Browser browser,
            long request,
            Supplier<CompletionStage<T>> query,
            Function<T, String> message,
            boolean opensPacket) {
        browser.pending++;
        CompletionStage<T> answer;
        try {
            answer = query.get();
        } catch (RuntimeException failure) {
            answer = CompletableFuture.failedFuture(failure);
        }
        answer.whenComplete((value, failure) -> {
            synchronized (this) {
                browser.pending--;
                // The browser may have gone while its answer was read.
                if (over || browsers.get(number) != browser) {
                    return;
                }
                if (failure != null) {
                    send(number, browser, InspectorProtocol.error(request, describe(failure)));
                    return;
                }
                if (send(number, browser, message.apply(value))) {
                    if (opensPacket) {
                        packetsOpened++;
                    }
                } else {
                    send(number, browser, InspectorProtocol.error(request, "the answer is too large to send"));
                }
            }
        });
    }

    private boolean send(int number, Browser browser, String message) {
        return browser.channel.seal(message, MAX_FRAME_BYTES)
                .map(frame -> {
                    connection.send(number, frame);
                    return true;
                })
                .orElse(false);
    }

    /** Only what the inspection says about a query reaches the browser; the rest goes to the log. */
    private String describe(Throwable failure) {
        Throwable cause = failure instanceof CompletionException && failure.getCause() != null
                ? failure.getCause()
                : failure;
        if (cause instanceof IllegalArgumentException || cause instanceof IllegalStateException) {
            return String.valueOf(cause.getMessage());
        }
        LOGGER.log(System.Logger.Level.WARNING, "an inspection query failed: " + replayId.value(), cause);
        return "the packets cannot be read; see the server log";
    }

    private void forget(int number) {
        Browser browser = browsers.remove(number);
        if (browser != null && browser.proven && proven() == 0) {
            arm();
        }
    }

    private int proven() {
        return (int) browsers.values().stream().filter(browser -> browser.proven).count();
    }

    private void announce(int connected) {
        callbacks.execute(() -> {
            try {
                listener.browserConnected(connected);
            } catch (RuntimeException failure) {
                LOGGER.log(System.Logger.Level.WARNING, "an inspection listener failed", failure);
            }
        });
    }

    /** Sets the one deadline that applies now. */
    private void arm() {
        disarm();
        if (over) {
            return;
        }
        RemoteInspectionEnd.Reason reason;
        Duration delay;
        if (proven() > 0) {
            reason = RemoteInspectionEnd.Reason.IDLE;
            delay = lifetime.idleTimeout();
        } else if (connections == 0) {
            reason = RemoteInspectionEnd.Reason.NO_BROWSER;
            delay = lifetime.connectTimeout();
        } else {
            reason = RemoteInspectionEnd.Reason.BROWSERS_GONE;
            delay = lifetime.reconnectGrace();
        }
        int armed = generation;
        expiry = timer.schedule(() -> expire(armed, reason), delay.toMillis(), TimeUnit.MILLISECONDS);
    }

    private synchronized void expire(int armed, RemoteInspectionEnd.Reason reason) {
        if (armed == generation) {
            end(reason);
        }
    }

    private void disarm() {
        generation++;
        if (expiry != null) {
            expiry.cancel(false);
            expiry = null;
        }
    }
}
