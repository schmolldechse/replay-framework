package dev.voldechse.replayframework.api.document.migration;

import dev.voldechse.replayframework.api.document.DocumentException;
import dev.voldechse.replayframework.api.document.io.Documents;
import dev.voldechse.replayframework.api.document.node.NumberNode;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class MigrationsTest {

    private final Migrations migrations = Migrations.builder(3)
            .assumeWhenAbsent(1)
            .step(1, document -> document.with("health", NumberNode.of(20)))
            .step(2, document -> document.without("xp")
                    .with("experience", document.node("xp").orElse(NumberNode.of(0))))
            .build();

    @Test
    void upgradesStepByStepAndWritesTheVersionFirst() {
        assertEquals("{\"version\":3,\"health\":20,\"experience\":5}",
                migrations.migrate(Documents.parse("{\"xp\":5}")).toString());
        assertEquals("{\"version\":3,\"a\":1}",
                migrations.migrate(Documents.parse("{\"a\":1,\"version\":3}")).toString());
    }

    @Test
    void rejectsNewerVersions() {
        DocumentException newer = assertThrows(DocumentException.class,
                () -> migrations.migrate(Documents.parse("{\"version\":4}")));

        assertEquals(DocumentException.Kind.INVALID, newer.kind());
        assertEquals(List.of("version"), newer.path());
    }

    @Test
    void requiresAContinuousChain() {
        assertThrows(IllegalStateException.class, () -> Migrations.builder(3).step(1, document -> document).build());
    }
}
