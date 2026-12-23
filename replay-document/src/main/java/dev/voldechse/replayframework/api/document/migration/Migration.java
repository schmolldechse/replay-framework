package dev.voldechse.replayframework.api.document.migration;

import dev.voldechse.replayframework.api.document.DocumentException;
import dev.voldechse.replayframework.api.document.node.Document;
/**
 * Turns a document of one version into the next version. Registered with
 * {@link Migrations.Builder#step(int, Migration)}.
 */
@FunctionalInterface
public interface Migration {

    /**
     * {@return the document in the next version, without the version key}
     *
     * @param document the document in the old version, without the version key
     * @throws DocumentException when the old document cannot be migrated
     */
    Document migrate(Document document);
}
