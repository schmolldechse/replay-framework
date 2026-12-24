package dev.voldechse.replayframework.core.remote;

import dev.voldechse.replayframework.api.failure.ReplayException;
import dev.voldechse.replayframework.api.id.ReplayId;
import dev.voldechse.replayframework.api.remote.RemoteSession;
import dev.voldechse.replayframework.api.remote.RemoteSessionEnd;
import dev.voldechse.replayframework.api.remote.RemoteSessionListener;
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

/**
 * One session that browsers join: the handshake with each, their requests and the end of the
 * session. A browser counts only once it has sent a message that opens with the key. Before that it
 * is not announced and does not keep the session alive.
 */
final class RelaySession implements RemoteSession, RelayConnector.Events {

    /** Most requests of one browser answered at a time. */
    static final int MAX_PENDING = 16;

    private static final System.Logger LOGGER = System.getLogger(RelaySession.class.getName());
    private static final int MAX_REQUEST_BYTES = 256 * 1024;
    private static final int MAX_FRAME_BYTES = 4 * 1024 * 1024;

    private final ReplayId replayId;
    private final SessionProtocol protocol;
    private final RemoteSessionListener listener;
    private final LifetimePolicy lifetime;
    private final ScheduledExecutorService timer;
    private final Executor callbacks;
    private final Consumer<RelaySession> released;
    private final SecureRandom random = new SecureRandom();
    private final byte[] key = new byte[SecureChannel.KEY_BYTES];
    private final Map<Integer, Browser> browsers = new HashMap<>();
    private final CompletableFuture<RemoteSessionEnd> ended = new CompletableFuture<>();
    private RelayConnector.Connection connection;
    private URI link;
    private ScheduledFuture<?> expiry;
    private int generation;
    private int connections;
    private boolean over;

    private static final class Browser {
        private SecureChannel channel;
        private boolean proven;
        private int pending;
    }

    RelaySession(
            ReplayId replayId,
            SessionProtocol protocol,
            RemoteSessionListener listener,
            LifetimePolicy lifetime,
            ScheduledExecutorService timer,
            Executor callbacks,
            Consumer<RelaySession> released) {
        this.replayId = Objects.requireNonNull(replayId, "replayId");
        this.protocol = Objects.requireNonNull(protocol, "protocol");
        this.listener = Objects.requireNonNull(listener, "listener");
        this.lifetime = Objects.requireNonNull(lifetime, "lifetime");
        this.timer = Objects.requireNonNull(timer, "timer");
        this.callbacks = Objects.requireNonNull(callbacks, "callbacks");
        this.released = Objects.requireNonNull(released, "released");
        random.nextBytes(key);
    }

    /** Where browsers find the session at the relay. It can only be derived from the link. */
    String address() {
        return SecureChannel.address(key);
    }

    /** Takes the connection of the session and starts waiting for browsers. */
    synchronized void attach(RelayConnector.Connection opened, URI viewer) {
        this.connection = Objects.requireNonNull(opened, "connection");
        String base = viewer.toString();
        this.link = URI.create(base + (base.endsWith("/") ? "" : "/") + protocol.route()
                + "#k=" + Base64.getUrlEncoder().withoutPadding().encodeToString(key));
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
    public CompletionStage<RemoteSessionEnd> ended() {
        return ended.minimalCompletionStage();
    }

    @Override
    public void close() {
        end(RemoteSessionEnd.Reason.STOPPED);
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
            SessionMessages.Incoming request = SessionMessages.read(browser.channel.open(frame), protocol);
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
            LOGGER.log(System.Logger.Level.DEBUG, "closing a browser of a session: " + exception.getMessage());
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
        end(RemoteSessionEnd.Reason.RELAY_LOST);
    }

    /** Ends the session once. Later calls change nothing. */
    synchronized void end(RemoteSessionEnd.Reason reason) {
        if (over) {
            return;
        }
        over = true;
        disarm();
        if (reason != RemoteSessionEnd.Reason.RELAY_LOST) {
            browsers.forEach((number, browser) -> {
                if (browser.proven) {
                    send(number, browser, SessionMessages.ended(reason.name()));
                }
            });
        }
        browsers.clear();
        RemoteSessionEnd result = new RemoteSessionEnd(reason, connections);
        CompletionStage<Void> leaving = connection == null
                ? CompletableFuture.completedFuture(null)
                : connection.close();
        protocol.close();
        released.accept(this);
        leaving.whenComplete((left, failure) -> ended.complete(result));
    }

    @Override
    public String toString() {
        return "RemoteSession[" + protocol.purpose() + ", " + replayId.value() + "]";
    }

    private void greet(int number, Browser browser, byte[] browserSalt) {
        byte[] serverSalt = new byte[SecureChannel.SALT_BYTES];
        random.nextBytes(serverSalt);
        browser.channel = SecureChannel.create(
                protocol.purpose(), key, browserSalt, serverSalt,
                SecureChannel.Role.SERVER, MAX_REQUEST_BYTES);
        connection.send(number, SecureChannel.saltFrame(SecureChannel.WELCOME, serverSalt));
    }

    private void answer(int number, Browser browser, SessionMessages.Incoming incoming) {
        long request = incoming.request();
        browser.pending++;
        CompletionStage<SessionProtocol.Reply> answer;
        try {
            answer = incoming.query().run();
        } catch (RuntimeException failure) {
            answer = CompletableFuture.failedFuture(failure);
        }
        answer.whenComplete((reply, failure) -> {
            synchronized (this) {
                browser.pending--;
                // The browser may have gone while its answer was read.
                if (over || browsers.get(number) != browser) {
                    return;
                }
                if (failure != null) {
                    send(number, browser, SessionMessages.error(request, describe(failure)));
                } else if (send(number, browser, SessionMessages.reply(request, reply))) {
                    reply.delivered().run();
                } else {
                    send(number, browser, SessionMessages.error(request, "the answer is too large to send"));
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

    /** Only what the protocol says about a request reaches the browser. The rest goes to the log. */
    private String describe(Throwable failure) {
        Throwable cause = failure instanceof CompletionException && failure.getCause() != null
                ? failure.getCause()
                : failure;
        if (cause instanceof ReplayException || cause instanceof IllegalArgumentException) {
            return String.valueOf(cause.getMessage());
        }
        LOGGER.log(System.Logger.Level.WARNING, "a request of " + this + " failed", cause);
        return protocol.failureMessage();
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
                LOGGER.log(System.Logger.Level.WARNING, "a session listener failed", failure);
            }
        });
    }

    /** Sets the one deadline that applies now. */
    private void arm() {
        disarm();
        if (over) {
            return;
        }
        RemoteSessionEnd.Reason reason;
        Duration delay;
        if (proven() > 0) {
            reason = RemoteSessionEnd.Reason.IDLE;
            delay = lifetime.idleTimeout();
        } else if (connections == 0) {
            reason = RemoteSessionEnd.Reason.NO_BROWSER;
            delay = lifetime.connectTimeout();
        } else {
            reason = RemoteSessionEnd.Reason.BROWSERS_GONE;
            delay = lifetime.reconnectGrace();
        }
        int armed = generation;
        expiry = timer.schedule(() -> expire(armed, reason), delay.toMillis(), TimeUnit.MILLISECONDS);
    }

    private synchronized void expire(int armed, RemoteSessionEnd.Reason reason) {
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
