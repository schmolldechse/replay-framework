package dev.voldechse.replayframework.core.remote;

import dev.voldechse.replayframework.api.document.format.ParseOptions;
import dev.voldechse.replayframework.api.document.format.Style;
import dev.voldechse.replayframework.api.document.format.json.JsonFormat;
import dev.voldechse.replayframework.api.document.node.Document;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.time.Duration;
import java.util.Base64;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Reaches the relay of the viewer over a WebSocket, which this server opens;
 * it needs no open port. The relay asks for a proof that this server has the
 * configured token; the token itself is never sent.
 *
 * <p>Control messages are JSON text; the frames of browsers are binary and
 * start with the browser's number as four bytes.</p>
 */
public final class WebSocketRelayConnector implements RelayConnector {

    private static final String HOST_PATH = "/relay/host";
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration HEARTBEAT = Duration.ofSeconds(30);
    private static final Duration SILENCE = Duration.ofSeconds(90);
    private static final Duration CLOSE_TIMEOUT = Duration.ofSeconds(2);
    private static final int CLIENT_PREFIX_BYTES = 4;
    private static final int MAX_FRAME_BYTES = CLIENT_PREFIX_BYTES + 64 * 1024;
    private static final int MAX_CONTROL_CHARS = 4 * 1024;
    /** The relay closes with it when the proof does not fit its token. */
    private static final int UNAUTHORIZED = 4401;
    /** Control messages are flat objects. */
    private static final JsonFormat JSON = JsonFormat.standard()
            .withOptions(ParseOptions.DEFAULT.withMaxDepth(4).withMaxLength(MAX_CONTROL_CHARS));

    private final URI relay;
    private final String token;
    private final HttpClient client;
    private final ScheduledExecutorService scheduler;

    /**
     * Creates a connector.
     *
     * @param relay address of the viewer that relays, as this server reaches
     *              it; {@code http}, {@code https}, {@code ws} or {@code wss}
     * @param token the relay's token
     */
    public WebSocketRelayConnector(URI relay, String token) {
        this.relay = hostAddress(Objects.requireNonNull(relay, "relay"));
        this.token = Objects.requireNonNull(token, "token");
        this.client = HttpClient.newBuilder().connectTimeout(CONNECT_TIMEOUT).build();
        ScheduledThreadPoolExecutor timer = new ScheduledThreadPoolExecutor(
                1, Thread.ofPlatform().daemon().name("replay-relay-", 0).factory());
        timer.setRemoveOnCancelPolicy(true);
        this.scheduler = timer;
    }

    static URI hostAddress(URI relay) {
        String scheme = switch (String.valueOf(relay.getScheme())) {
            case "http", "ws" -> "ws";
            case "https", "wss" -> "wss";
            default -> throw new IllegalArgumentException("the relay address needs http, https, ws or wss: " + relay);
        };
        if (relay.getRawAuthority() == null) {
            throw new IllegalArgumentException("the relay address needs a host: " + relay);
        }
        String path = relay.getRawPath() == null ? "" : relay.getRawPath().replaceAll("/+$", "");
        return URI.create(scheme + "://" + relay.getRawAuthority() + path + HOST_PATH);
    }

    @Override
    public CompletionStage<Connection> connect(String address, Events events) {
        Socket socket = new Socket(
                Objects.requireNonNull(address, "address"), Objects.requireNonNull(events, "events"));
        return client.newWebSocketBuilder()
                .connectTimeout(CONNECT_TIMEOUT)
                .buildAsync(relay, socket)
                .exceptionallyCompose(failure -> CompletableFuture.failedFuture(unreachable(failure)))
                .thenCompose(webSocket -> socket.ready)
                .orTimeout(CONNECT_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)
                .whenComplete((connection, failure) -> {
                    if (failure != null) {
                        socket.close();
                    }
                });
    }

    @Override
    public void close() {
        scheduler.shutdownNow();
        client.shutdownNow();
    }

    private static Throwable unreachable(Throwable failure) {
        Throwable cause = failure instanceof CompletionException && failure.getCause() != null
                ? failure.getCause()
                : failure;
        if (cause instanceof WebSocketHandshakeException refused) {
            return new IOException("the relay answered with status " + refused.getResponse().statusCode()
                    + "; is the relay switched on?", refused);
        }
        return new IOException("the relay cannot be reached", cause);
    }

    /**
     * Proves that this server has the token of the relay, for one session and
     * one question of the relay. Whoever reads it can neither tell the token
     * nor use the proof again.
     */
    static String proof(String token, String nonce, String address) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(token.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] proof = mac.doFinal(("replay-relay/1|" + nonce + "|" + address).getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(proof);
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("every Java runtime has HmacSHA256", exception);
        }
    }

    /** One WebSocket: the listener that reads it and the connection that writes it. */
    private final class Socket implements WebSocket.Listener, Connection {

        private final String address;
        private final Events events;
        private final CompletableFuture<Connection> ready = new CompletableFuture<>();
        private final StringBuilder text = new StringBuilder();
        private final ByteArrayOutputStream binary = new ByteArrayOutputStream();
        private volatile long heard = System.nanoTime();
        private WebSocket webSocket;
        // The WebSocket takes one message at a time.
        private CompletableFuture<WebSocket> tail;
        private ScheduledFuture<?> heartbeat;
        private boolean over;

        private Socket(String address, Events events) {
            this.address = address;
            this.events = events;
        }

        @Override
        public void onOpen(WebSocket opened) {
            synchronized (this) {
                webSocket = opened;
                tail = CompletableFuture.completedFuture(opened);
                if (over) {
                    opened.abort();
                    return;
                }
                heartbeat = scheduler.scheduleAtFixedRate(
                        this::beat, HEARTBEAT.toMillis(), HEARTBEAT.toMillis(), TimeUnit.MILLISECONDS);
            }
            opened.request(1);
        }

        @Override
        public CompletionStage<?> onText(WebSocket source, CharSequence data, boolean last) {
            heard = System.nanoTime();
            text.append(data);
            if (text.length() > MAX_CONTROL_CHARS) {
                fail("the relay sent too much");
                return null;
            }
            if (last) {
                String message = text.toString();
                text.setLength(0);
                try {
                    control((Document) JSON.read(message));
                } catch (RuntimeException exception) {
                    fail("the relay sent an unknown message");
                    return null;
                }
            }
            source.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onBinary(WebSocket source, ByteBuffer data, boolean last) {
            heard = System.nanoTime();
            if (binary.size() + data.remaining() > MAX_FRAME_BYTES) {
                fail("the relay sent too much");
                return null;
            }
            byte[] part = new byte[data.remaining()];
            data.get(part);
            binary.writeBytes(part);
            if (last) {
                ByteBuffer frame = ByteBuffer.wrap(binary.toByteArray());
                binary.reset();
                if (frame.remaining() < CLIENT_PREFIX_BYTES) {
                    fail("the relay sent a frame without a browser");
                    return null;
                }
                int browser = frame.getInt();
                byte[] content = new byte[frame.remaining()];
                frame.get(content);
                events.received(browser, content);
            }
            source.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onPing(WebSocket source, ByteBuffer message) {
            heard = System.nanoTime();
            source.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onPong(WebSocket source, ByteBuffer message) {
            heard = System.nanoTime();
            source.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket source, int statusCode, String reason) {
            fail(statusCode == UNAUTHORIZED
                    ? "the relay refused the token (relay.token)"
                    : "the relay closed the connection: " + statusCode + " " + reason);
            return null;
        }

        @Override
        public void onError(WebSocket source, Throwable error) {
            fail("the connection to the relay broke");
        }

        private void control(Document message) {
            switch (Requests.text(message.node("type").orElseThrow())) {
                case "challenge" -> tell(Document.builder()
                        .put("type", "open")
                        .put("session", address)
                        .put("proof", proof(token, Requests.text(message.node("nonce").orElseThrow()), address)));
                case "opened" -> ready.complete(this);
                case "joined" -> events.joined(client(message));
                case "left" -> events.left(client(message));
                default -> throw new IllegalStateException("unknown control message");
            }
        }

        private static int client(Document message) {
            return Requests.number(message.node("client").orElseThrow()).intValueExact();
        }

        @Override
        public void send(int browser, byte[] frame) {
            byte[] addressed = ByteBuffer.allocate(CLIENT_PREFIX_BYTES + frame.length)
                    .putInt(browser)
                    .put(frame)
                    .array();
            enqueue(target -> target.sendBinary(ByteBuffer.wrap(addressed), true));
        }

        @Override
        public void disconnect(int browser) {
            tell(Document.builder().put("type", "disconnect").put("client", browser));
        }

        private void tell(Document.Builder control) {
            String message = JSON.write(control.build(), Style.COMPACT);
            enqueue(target -> target.sendText(message, true));
        }

        private synchronized void enqueue(Function<WebSocket, CompletableFuture<WebSocket>> message) {
            if (over || tail == null) {
                return;
            }
            tail = tail.thenCompose(message);
            tail.whenComplete((sent, failure) -> {
                if (failure != null) {
                    fail("a message cannot be sent to the relay");
                }
            });
        }

        @Override
        public synchronized CompletionStage<Void> close() {
            if (over) {
                return CompletableFuture.completedFuture(null);
            }
            over = true;
            if (tail == null) {
                return CompletableFuture.completedFuture(null);
            }
            heartbeat.cancel(false);
            WebSocket closing = webSocket;
            return tail.thenCompose(target -> target.sendClose(WebSocket.NORMAL_CLOSURE, ""))
                    .orTimeout(CLOSE_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)
                    .handle((closed, failure) -> {
                        closing.abort();
                        return null;
                    });
        }

        private void beat() {
            if (System.nanoTime() - heard > SILENCE.toNanos()) {
                fail("the relay is silent");
                return;
            }
            synchronized (this) {
                if (!over) {
                    webSocket.sendPing(ByteBuffer.allocate(0));
                }
            }
        }

        /** The connection broke; the session hears of it on another thread, free of any lock. */
        private void fail(String reason) {
            synchronized (this) {
                if (over) {
                    return;
                }
                over = true;
                if (heartbeat != null) {
                    heartbeat.cancel(false);
                }
                if (webSocket != null) {
                    webSocket.abort();
                }
            }
            if (!ready.completeExceptionally(new IOException(reason))) {
                scheduler.execute(events::lost);
            }
        }
    }
}
