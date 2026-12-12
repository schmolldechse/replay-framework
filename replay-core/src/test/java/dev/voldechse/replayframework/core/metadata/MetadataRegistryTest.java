package dev.voldechse.replayframework.core.metadata;

import dev.voldechse.replayframework.api.document.Codec;
import dev.voldechse.replayframework.api.document.codec.Codecs;
import dev.voldechse.replayframework.api.document.node.StringNode;
import dev.voldechse.replayframework.api.document.type.ValueType;
import dev.voldechse.replayframework.api.metadata.QueryCapabilities;
import dev.voldechse.replayframework.api.metadata.ReplayMetadataKey;
import java.util.List;
import net.kyori.adventure.key.Key;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class MetadataRegistryTest {

    private static final QueryCapabilities CAPABILITIES = QueryCapabilities.of(
            QueryCapabilities.Operation.EQUALITY,
            new QueryCapabilities.Operation[]{QueryCapabilities.Operation.EXISTENCE});

    @Test
    void registersSameDefinitionIdempotentlyAndResolvesByCanonicalKey() {
        ReplayMetadataKey<String> key = key(Codecs.STRING);
        MetadataRegistry registry = new MetadataRegistry();

        registry.register(key);
        registry.register(key);

        MetadataRegistry.RegisteredKey<?> registered = registry.require(Key.key("example:arena"));
        assertSame(key, registered.definition());
    }

    @Test
    void rejectsConflictingCodecWithoutReplacingExistingDefinition() {
        ReplayMetadataKey<String> original = key(Codecs.STRING);
        ReplayMetadataKey<String> conflicting = key(Codec.of("string", StringNode::of, node -> "other"));
        MetadataRegistry registry = new MetadataRegistry();
        registry.register(original);

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> registry.register(conflicting));

        assertEquals("metadata key conflicts with existing definition: example:arena",
                exception.getMessage());
        assertSame(original, registry.require(Key.key("example:arena")).definition());
    }

    @Test
    void derivedCodecsOfTheSameTypeAreTheSameDefinition() {
        ReplayMetadataKey<List<String>> first = ReplayMetadataKey.of(
                Key.key("example:tags"), new ValueType<List<String>>() {}, CAPABILITIES);
        ReplayMetadataKey<List<String>> second = ReplayMetadataKey.of(
                Key.key("example:tags"), new ValueType<List<String>>() {}, CAPABILITIES);
        ReplayMetadataKey<List<Integer>> otherType = ReplayMetadataKey.of(
                Key.key("example:tags"), new ValueType<List<Integer>>() {}, CAPABILITIES);
        MetadataRegistry registry = new MetadataRegistry();

        registry.register(first);
        registry.register(second);

        assertSame(first, registry.require(Key.key("example:tags")).definition());
        assertThrows(IllegalArgumentException.class, () -> registry.register(otherType));
    }

    private static ReplayMetadataKey<String> key(Codec<String> codec) {
        return ReplayMetadataKey.of(Key.key("example:arena"), String.class, codec, CAPABILITIES);
    }
}
