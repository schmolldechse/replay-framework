package dev.voldechse.replayframework.api.document.schema;

import dev.voldechse.replayframework.api.document.DocumentException;
import dev.voldechse.replayframework.api.document.Field;
import dev.voldechse.replayframework.api.document.node.Document;
import dev.voldechse.replayframework.api.document.node.Node;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * The expected shape of a document: its fields and nested sections. Made for
 * configuration files, where a user wants every mistake at once, not one per
 * restart.
 *
 * <pre>{@code
 * static final Schema CONFIG = Schema.builder()
 *         .field(LANGUAGE)
 *         .section("storage", Schema.builder().field(BUCKET).field(PORT).build())
 *         .build();
 *
 * Document file = Documents.readIfExists(path).orElse(Document.empty());
 * List<DocumentException> problems = CONFIG.validate(file);
 * }</pre>
 *
 * <p>A field without default is required. In a strict schema keys that are
 * neither a field nor a section are reported as
 * {@link DocumentException.Kind#UNKNOWN_FIELD}. A tolerant schema ignores
 * them.</p>
 */
public final class Schema {

    private final List<Field<?>> fields;
    private final Map<String, Schema> sections;
    private final boolean strict;

    private Schema(List<Field<?>> fields, Map<String, Schema> sections, boolean strict) {
        this.fields = List.copyOf(fields);
        this.sections = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(sections));
        this.strict = strict;
    }

    /** {@return a builder of a tolerant schema} */
    public static Builder builder() {
        return new Builder();
    }

    /** {@return the fields in order} */
    public List<Field<?>> fields() {
        return fields;
    }

    /** {@return the sections by key, in order} */
    public Map<String, Schema> sections() {
        return sections;
    }

    /** {@return whether unknown keys are reported} */
    public boolean isStrict() {
        return strict;
    }

    /**
     * Checks a document and collects every problem.
     *
     * @param document the document
     * @return the problems in document order, each with its full path, empty when valid
     */
    public List<DocumentException> validate(Document document) {
        List<DocumentException> problems = new ArrayList<>();
        collect(document, problems);
        return List.copyOf(problems);
    }

    /**
     * {@return the document, unchanged}
     *
     * @param document the document
     * @throws DocumentException the first problem, with the others attached as suppressed
     */
    public Document check(Document document) {
        List<DocumentException> problems = validate(document);
        if (!problems.isEmpty()) {
            DocumentException first = problems.getFirst();
            for (int index = 1; index < problems.size(); index++) {
                first.addSuppressed(problems.get(index));
            }
            throw first;
        }
        return document;
    }

    private void collect(Document document, List<DocumentException> problems) {
        Set<String> known = new LinkedHashSet<>();
        for (Field<?> field : fields) {
            known.add(field.name());
            known.addAll(field.aliases());
            try {
                field.requireFrom(document);
            } catch (DocumentException problem) {
                problems.add(problem);
            }
        }
        sections.forEach((key, schema) -> {
            known.add(key);
            Optional<Node> node = document.node(key).filter(found -> !found.isNull());
            if (node.isEmpty()) {
                schema.collect(Document.empty(), problems, key);
            } else if (node.get() instanceof Document section) {
                schema.collect(section, problems, key);
            } else {
                problems.add(DocumentException.wrongType("object", node.get()).within(key));
            }
        });
        if (strict) {
            for (String key : document.keys()) {
                if (!known.contains(key)) {
                    problems.add(DocumentException.unknownField(key));
                }
            }
        }
    }

    private void collect(Document section, List<DocumentException> problems, String key) {
        List<DocumentException> nested = new ArrayList<>();
        collect(section, nested);
        for (DocumentException problem : nested) {
            problems.add(problem.within(key));
        }
    }

    /** Builds a {@link Schema}. Not thread-safe. */
    public static final class Builder {

        private final List<Field<?>> fields = new ArrayList<>();
        private final Map<String, Schema> sections = new LinkedHashMap<>();
        private final Set<String> keys = new LinkedHashSet<>();
        private boolean strict;

        private Builder() {
        }

        /**
         * {@return this builder}
         *
         * @param field a field, required unless it has a default
         */
        public Builder field(Field<?> field) {
            claim(Objects.requireNonNull(field, "field").name());
            fields.add(field);
            return this;
        }

        /**
         * {@return this builder}
         *
         * @param fields fields to add in order
         */
        public Builder fields(List<? extends Field<?>> fields) {
            fields.forEach(this::field);
            return this;
        }

        /**
         * {@return this builder}
         *
         * @param key the key of the nested object
         * @param schema its schema
         */
        public Builder section(String key, Schema schema) {
            claim(Objects.requireNonNull(key, "key"));
            sections.put(key, Objects.requireNonNull(schema, "schema"));
            return this;
        }

        /** {@return this builder, reporting unknown keys at this level} */
        public Builder strict() {
            this.strict = true;
            return this;
        }

        /** {@return the schema} */
        public Schema build() {
            return new Schema(fields, sections, strict);
        }

        private void claim(String key) {
            if (!keys.add(key)) {
                throw new IllegalArgumentException("Duplicate key " + key);
            }
        }
    }
}
