package dev.voldechse.replayframework.api.document.codec.reflect;

import dev.voldechse.replayframework.api.document.Codec;
import dev.voldechse.replayframework.api.document.DocumentException;
import dev.voldechse.replayframework.api.document.codec.Codecs;
import dev.voldechse.replayframework.api.document.io.Documents;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RecordCodecTest {

    enum Kind { DISK, S3 }

    record Target(Kind kind, @DocumentName(value = "bucket-name", aliases = "bucket") String bucket) {
    }

    record Storage(
            String name,
            int port,
            Optional<Duration> timeout,
            List<Target> targets,
            Set<String> tags,
            Map<UUID, Integer> quotas,
            @DocumentIgnore String cache,
            @DocumentIgnore int counter) {
    }

    record Positive(int value) {
        Positive {
            if (value <= 0) {
                throw new IllegalArgumentException("must be positive");
            }
        }
    }

    record Tree(String label, List<Tree> children) {
    }

    record Money(long cents) {
    }

    record Wallet(Money balance) {
    }

    record Measured(String name, @DocumentNullable Long limit, @DocumentNullable Double load) {
    }

    record PrimitiveNullable(@DocumentNullable int count) {
    }

    @Test
    void nullableComponentsReadAbsentAsNullAndAreLeftOut() {
        Codec<Measured> codec = RecordCodec.of(Measured.class);

        assertEquals("{\"name\":\"tick\",\"load\":0.5}", Documents.toJson(new Measured("tick", null, 0.5), codec));
        assertEquals(new Measured("tick", null, null), Documents.parse("{\"name\":\"tick\",\"limit\":null}", codec));
        assertEquals(new Measured("tick", 7L, null), Documents.parse("{\"name\":\"tick\",\"limit\":7}", codec));
        assertEquals("limit: expected integer, got string", assertThrows(DocumentException.class,
                () -> Documents.parse("{\"name\":\"tick\",\"limit\":\"seven\"}", codec)).getMessage());
        assertEquals("name: required", assertThrows(DocumentException.class,
                () -> Documents.parse("{\"limit\":7}", codec)).getMessage());
        assertThrows(IllegalArgumentException.class, () -> RecordCodec.of(PrimitiveNullable.class));
    }

    record Unsupported(StringBuilder text) {
    }

    private final Codec<Storage> codec = RecordCodec.of(Storage.class);

    @Test
    void roundTripsWithNamesAndOmitsEmptyValues() {
        UUID owner = UUID.fromString("00000000-0000-0000-0000-000000000001");
        Storage storage = new Storage("main", 5432, Optional.of(Duration.ofSeconds(5)),
                List.of(new Target(Kind.S3, "replays")), Set.of("hot"), Map.of(owner, 3), "cached", 7);

        String json = Documents.toJson(storage, codec);

        assertEquals("{\"name\":\"main\",\"port\":5432,\"timeout\":\"PT5S\","
                + "\"targets\":[{\"kind\":\"S3\",\"bucket-name\":\"replays\"}],\"tags\":[\"hot\"],"
                + "\"quotas\":{\"00000000-0000-0000-0000-000000000001\":3}}", json);
        assertEquals(new Storage("main", 5432, Optional.of(Duration.ofSeconds(5)),
                List.of(new Target(Kind.S3, "replays")), Set.of("hot"), Map.of(owner, 3), null, 0),
                Documents.parse(json, codec));
    }

    @Test
    void absentContainersAreEmptyAndOtherComponentsRequired() {
        Storage storage = Documents.parse("{\"name\":\"main\",\"port\":1}", codec);

        assertEquals(Optional.empty(), storage.timeout());
        assertEquals(List.of(), storage.targets());
        assertEquals(Map.of(), storage.quotas());
        assertEquals("port: required",
                assertThrows(DocumentException.class, () -> Documents.parse("{\"name\":\"main\"}", codec)).getMessage());
        assertEquals("{\"name\":\"main\",\"port\":1}",
                Documents.toJson(new Storage("main", 1, Optional.empty(), null, null, null, null, 0), codec));
    }

    @Test
    void reportsNestedPaths() {
        DocumentException failure = assertThrows(DocumentException.class, () -> Documents.parse(
                "{\"name\":\"main\",\"port\":1,\"targets\":[{\"kind\":\"DISK\",\"bucket-name\":\"a\"},{\"kind\":\"TAPE\"}]}",
                codec));

        assertEquals(List.of("targets", 1, "kind"), failure.path());
        assertEquals(DocumentException.Kind.INVALID, failure.kind());
    }

    @Test
    void readsFormerNames() {
        assertEquals(new Target(Kind.DISK, "old"),
                Documents.parse("{\"kind\":\"disk\",\"bucket\":\"old\"}", RecordCodec.of(Target.class)));
    }

    @Test
    void strictRejectsUnknownKeys() {
        RecordCodec<Target> tolerant = RecordCodec.of(Target.class);
        String json = "{\"kind\":\"DISK\",\"bucket-name\":\"a\",\"extra\":true}";

        assertEquals(new Target(Kind.DISK, "a"), Documents.parse(json, tolerant));
        DocumentException failure = assertThrows(DocumentException.class, () -> Documents.parse(json, tolerant.strict()));
        assertEquals(DocumentException.Kind.UNKNOWN_FIELD, failure.kind());
        assertEquals("extra: unknown field", failure.getMessage());
    }

    @Test
    void constructorChecksBecomeInvalid() {
        DocumentException failure = assertThrows(DocumentException.class,
                () -> Documents.parse("{\"value\":0}", RecordCodec.of(Positive.class)));

        assertEquals(DocumentException.Kind.INVALID, failure.kind());
        assertEquals("must be positive", failure.getMessage());
    }

    @Test
    void supportsRecursiveRecords() {
        Codec<Tree> trees = RecordCodec.of(Tree.class);
        Tree tree = new Tree("root", List.of(new Tree("leaf", List.of())));

        assertEquals(tree, Documents.parse(Documents.toJson(tree, trees), trees));
    }

    @Test
    void customCodecsApplyToNestedTypes() {
        Codec<Money> money = Codecs.STRING.xmap(text -> new Money(Long.parseLong(text.replace(".", ""))),
                value -> value.cents() / 100 + "." + String.format("%02d", value.cents() % 100));
        Codec<Wallet> wallets = RecordCodec.builder(Wallet.class).codec(Money.class, money).build();

        assertEquals("{\"balance\":\"12.05\"}", Documents.toJson(new Wallet(new Money(1205)), wallets));
        assertEquals(new Wallet(new Money(1205)), Documents.parse("{\"balance\":\"12.05\"}", wallets));
    }

    @Test
    void unsupportedTypesFailWhenTheCodecIsCreated() {
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> RecordCodec.of(Unsupported.class));

        assertTrue(failure.getMessage().contains("Unsupported.text"), failure.getMessage());
    }
}
