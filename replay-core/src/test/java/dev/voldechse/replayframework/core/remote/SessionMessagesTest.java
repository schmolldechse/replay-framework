package dev.voldechse.replayframework.core.remote;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.voldechse.replayframework.api.document.node.ArrayNode;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.document.node.StringNode;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;

class SessionMessagesTest {

    @Test
    void writesTheFramesAsBefore() {
        Document value = Document.builder()
                .put("title", "<b>Grand final</b> é")
                .put("rate", 0.25)
                .put("count", 9_007_199_254_740_993L)
                .put("tags", ArrayNode.of(StringNode.of("a")))
                .put("note", Requests.string(null))
                .build();

        assertEquals("{\"type\":\"overview\",\"request\":7,\"overview\":{\"title\":\"<b>Grand final</b> é\","
                        + "\"rate\":0.25,\"count\":9007199254740993,\"tags\":[\"a\"],\"note\":null}}",
                SessionMessages.reply(7, SessionProtocol.Reply.of("overview", "overview", value)));
        assertEquals("{\"type\":\"error\",\"request\":3,\"message\":\"the \\\"packets\\\" cannot be read\"}",
                SessionMessages.error(3, "the \"packets\" cannot be read"));
        assertEquals("{\"type\":\"ended\",\"reason\":\"closed\"}", SessionMessages.ended("closed"));
    }

    @Test
    void readsTheRequestNumberAndType() throws IOException {
        List<String> types = new ArrayList<>();
        SessionProtocol protocol = protocol(types);

        assertEquals(12, SessionMessages.read("{\"type\":\"echo\",\"request\":12}", protocol).request());
        assertEquals(13, SessionMessages.read("{\"request\":\"13\",\"type\":\"echo\"}", protocol).request());
        assertEquals(List.of("echo", "echo"), types);
    }

    @Test
    void rejectsWhatIsNotARequest() {
        SessionProtocol protocol = protocol(new ArrayList<>());
        String deep = "{\"type\":\"echo\",\"request\":1,\"x\":" + "[".repeat(40) + "]".repeat(40) + "}";

        for (String message : List.of("[]", "{\"type\":\"echo\"}", "{\"type\":1,\"request\":1}",
                "{\"type\":\"echo\",\"request\":1.5}", "{\"type\":\"echo\",\"request\":-1}",
                "{\"type\":\"echo\",\"request\":1,\"request\":2}", "{\"type\":\"echo\",\"request\":1} {}", deep)) {
            assertThrows(IOException.class, () -> SessionMessages.read(message, protocol), message);
        }
    }

    private static SessionProtocol protocol(List<String> types) {
        return new SessionProtocol() {
            @Override
            public String route() {
                return "t";
            }

            @Override
            public String purpose() {
                return "test";
            }

            @Override
            public Query read(String type, Document request) {
                types.add(type);
                return () -> CompletableFuture.completedFuture(Reply.of(type, "said", StringNode.of(type)));
            }

            @Override
            public String failureMessage() {
                return "see the server log";
            }

            @Override
            public void close() {
            }
        };
    }
}
