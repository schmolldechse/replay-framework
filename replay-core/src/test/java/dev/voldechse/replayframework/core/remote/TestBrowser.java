package dev.voldechse.replayframework.core.remote;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.networknt.schema.InputFormat;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Optional;
import java.util.Set;

/**
 * The viewer's side of one connection. With a schema, every message in either
 * direction has to fit it.
 */
public final class TestBrowser {

    private final FakeRelay relay;
    private final int number;
    private final SecureChannel channel;
    private final Optional<JsonSchema> schema;

    public TestBrowser(FakeRelay relay, int number, String purpose, URI link) throws IOException {
        this(relay, number, purpose, link, Optional.empty());
    }

    public TestBrowser(FakeRelay relay, int number, String purpose, URI link, String schemaResource)
            throws IOException {
        this(relay, number, purpose, link, Optional.of(schema(schemaResource)));
    }

    private TestBrowser(FakeRelay relay, int number, String purpose, URI link, Optional<JsonSchema> schema)
            throws IOException {
        this.relay = relay;
        this.number = number;
        this.schema = schema;
        String address = link.toString();
        byte[] key = Base64.getUrlDecoder().decode(address.substring(address.indexOf("#k=") + 3));
        byte[] salt = new byte[SecureChannel.SALT_BYTES];
        salt[0] = (byte) number;
        relay.events.joined(number);
        relay.events.received(number, SecureChannel.saltFrame(SecureChannel.HELLO, salt));
        byte[] serverSalt = SecureChannel.readSalt(relay.connection.next(number), SecureChannel.WELCOME);
        channel = SecureChannel.create(
                purpose, key, FakeRelay.SESSION, salt, serverSalt, SecureChannel.Role.BROWSER, 1024 * 1024);
    }

    public byte[] seal(String message) {
        assertFits(message);
        return channel.seal(message, 64 * 1024).orElseThrow();
    }

    public void send(String message) {
        relay.events.received(number, seal(message));
    }

    public JsonObject read() throws IOException {
        String message = channel.open(relay.connection.next(number));
        assertFits(message);
        return JsonParser.parseString(message).getAsJsonObject();
    }

    public JsonObject ask(String message) throws IOException {
        send(message);
        return read();
    }

    private void assertFits(String message) {
        schema.ifPresent(validator ->
                assertEquals(Set.of(), validator.validate(message, InputFormat.JSON), message));
    }

    private static JsonSchema schema(String resource) {
        try (InputStream input = TestBrowser.class.getResourceAsStream(resource)) {
            JsonObject root = JsonParser.parseString(new String(input.readAllBytes(), StandardCharsets.UTF_8))
                    .getAsJsonObject();
            // The validator wants an absolute $id; the file name is what the viewer's generator uses.
            root.remove("$id");
            return JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V7).getSchema(root.toString());
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }
}
