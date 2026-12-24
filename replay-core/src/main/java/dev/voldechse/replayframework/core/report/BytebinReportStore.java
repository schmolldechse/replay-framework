package dev.voldechse.replayframework.core.report;

import dev.voldechse.replayframework.api.document.DocumentException;
import dev.voldechse.replayframework.api.document.format.json.JsonFormat;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.document.node.StringNode;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * A <a href="https://github.com/lucko/bytebin">bytebin</a> store:
 * {@code POST /post} stores the body and answers with its key in the
 * {@code Location} header and as {@code {"key": …}}.
 */
public final class BytebinReportStore implements ReportStore {

    private static final Pattern ID = Pattern.compile("[A-Za-z0-9_-]{1,64}");
    private static final Duration TIMEOUT = Duration.ofSeconds(30);

    private final URI post;
    private final HttpClient client;

    /**
     * Creates a store.
     *
     * @param address address of the bytebin instance, as this server reaches it
     */
    public BytebinReportStore(URI address) {
        String base = Objects.requireNonNull(address, "address").toString();
        this.post = URI.create(base + (base.endsWith("/") ? "" : "/") + "post");
        this.client = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();
    }

    @Override
    public String upload(byte[] envelope) throws IOException {
        HttpRequest request = HttpRequest.newBuilder(post)
                .timeout(TIMEOUT)
                .header("Content-Type", "application/x-replay-report")
                .header("User-Agent", "replay-framework")
                .POST(HttpRequest.BodyPublishers.ofByteArray(envelope))
                .build();
        try {
            return id(client.send(request, HttpResponse.BodyHandlers.ofString()));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("interrupted while uploading a report");
        }
    }

    private static String id(HttpResponse<String> response) throws IOException {
        if (response.statusCode() / 100 != 2) {
            throw new IOException("the report store answered with status " + response.statusCode());
        }
        return response.headers().firstValue("Location")
                .map(location -> location.substring(location.lastIndexOf('/') + 1))
                .or(() -> bodyKey(response.body()))
                .filter(value -> ID.matcher(value).matches())
                .orElseThrow(() -> new IOException("the report store answered without a key"));
    }

    private static Optional<String> bodyKey(String body) {
        try {
            if (JsonFormat.standard().read(body) instanceof Document document) {
                return document.node("key")
                        .filter(StringNode.class::isInstance)
                        .map(key -> ((StringNode) key).value());
            }
            return Optional.empty();
        } catch (DocumentException exception) {
            return Optional.empty();
        }
    }

    @Override
    public void close() {
        client.shutdownNow();
    }
}
