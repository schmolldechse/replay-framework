package dev.voldechse.replayframework.core.remote;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/** A relay in memory: tests speak for it and read what the server sends. */
public final class FakeRelay implements RelayConnector {

    public static final String SESSION = "abcdefghijklmnopqrstuv";

    public final Link connection = new Link();
    public Events events;
    public boolean refuse;
    public boolean closed;

    @Override
    public CompletionStage<Connection> connect(Events listener) {
        events = listener;
        return refuse
                ? CompletableFuture.failedFuture(new IOException("refused"))
                : CompletableFuture.completedFuture(connection);
    }

    @Override
    public void close() {
        closed = true;
    }

    /** The one session at the relay. */
    public static final class Link implements Connection {

        private final Map<Integer, LinkedBlockingQueue<byte[]>> sent = new HashMap<>();
        public final List<Integer> disconnected = new ArrayList<>();
        public boolean closed;

        private synchronized LinkedBlockingQueue<byte[]> queue(int browser) {
            return sent.computeIfAbsent(browser, ignored -> new LinkedBlockingQueue<>());
        }

        byte[] next(int browser) throws IOException {
            try {
                byte[] frame = queue(browser).poll(5, TimeUnit.SECONDS);
                if (frame == null) {
                    throw new IOException("nothing was sent");
                }
                return frame;
            } catch (InterruptedException exception) {
                throw new IOException(exception);
            }
        }

        @Override
        public String session() {
            return SESSION;
        }

        @Override
        public void send(int browser, byte[] frame) {
            queue(browser).add(frame);
        }

        @Override
        public void disconnect(int browser) {
            disconnected.add(browser);
        }

        @Override
        public CompletionStage<Void> close() {
            closed = true;
            return CompletableFuture.completedFuture(null);
        }
    }
}
