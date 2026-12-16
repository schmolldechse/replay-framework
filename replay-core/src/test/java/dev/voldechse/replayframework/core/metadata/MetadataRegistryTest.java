package dev.voldechse.replayframework.core.metadata;

import dev.voldechse.replayframework.core.TestPlugin;
import dev.voldechse.replayframework.core.marker.MarkerRegistry;
import dev.voldechse.replayframework.api.document.Codec;
import dev.voldechse.replayframework.api.document.codec.Codecs;
import dev.voldechse.replayframework.api.document.node.StringNode;
import dev.voldechse.replayframework.api.document.type.ValueType;
import dev.voldechse.replayframework.api.marker.ReplayMarkers;
import dev.voldechse.replayframework.api.metadata.QueryCapabilities;
import dev.voldechse.replayframework.api.metadata.ReplayMetadataKey;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import net.kyori.adventure.key.Key;
import org.bukkit.plugin.Plugin;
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
        MetadataRegistry registry = new MetadataRegistry(new MarkerRegistry());

        Plugin plugin = TestPlugin.enabled();

        registry.register(plugin, key);
        registry.register(plugin, key);

        MetadataRegistry.RegisteredKey<?> registered = registry.require(Key.key("example:arena"));
        assertSame(key, registered.definition());
    }

    @Test
    void rejectsConflictingCodecWithoutReplacingExistingDefinition() {
        ReplayMetadataKey<String> original = key(Codecs.STRING);
        ReplayMetadataKey<String> conflicting = key(Codec.of("string", StringNode::of, node -> "other"));
        MetadataRegistry registry = new MetadataRegistry(new MarkerRegistry());
        registry.register(TestPlugin.enabled(), original);

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> registry.register(TestPlugin.enabled(), conflicting));

        assertEquals("metadata key already registered: example:arena",
                exception.getMessage());
        assertSame(original, registry.require(Key.key("example:arena")).definition());
    }

    @Test
    void aKeyThatDescribesTheSameFieldResolvesToTheRegisteredDefinition() {
        ReplayMetadataKey<List<String>> registered = ReplayMetadataKey.of(
                Key.key("example:tags"), new ValueType<List<String>>() {}, CAPABILITIES);
        ReplayMetadataKey<List<String>> described = ReplayMetadataKey.of(
                Key.key("example:tags"), new ValueType<List<String>>() {}, CAPABILITIES);
        ReplayMetadataKey<List<Integer>> otherType = ReplayMetadataKey.of(
                Key.key("example:tags"), new ValueType<List<Integer>>() {}, CAPABILITIES);
        MetadataRegistry registry = new MetadataRegistry(new MarkerRegistry());
        registry.register(TestPlugin.enabled(), registered);

        assertSame(registered, registry.require(described).definition());
        assertThrows(IllegalArgumentException.class, () -> registry.require(otherType));
        assertThrows(IllegalArgumentException.class,
                () -> registry.register(TestPlugin.enabled(), described));
    }

    @Test
    void aNameBelongsToOneOwnerUntilThatOwnerIsDisabled() {
        AtomicBoolean enabled = new AtomicBoolean(true);
        Plugin first = TestPlugin.create("game", enabled);
        Plugin reloaded = TestPlugin.create("game", new AtomicBoolean(true));
        ReplayMetadataKey<String> old = key(Codecs.STRING);
        ReplayMetadataKey<String> fresh = key(Codecs.STRING);
        MetadataRegistry registry = new MetadataRegistry(new MarkerRegistry());
        registry.register(first, old);
        assertThrows(IllegalArgumentException.class, () -> registry.register(reloaded, fresh));

        enabled.set(false);
        registry.retire(first);
        // Still readable while the plugin cleans up, but free for a successor.
        assertSame(old, registry.require(Key.key("example:arena")).definition());
        assertThrows(IllegalStateException.class, () -> registry.register(first, old));
        registry.register(reloaded, fresh);
        registry.purge();

        assertSame(fresh, registry.require(Key.key("example:arena")).definition());
    }

    @Test
    void releasingAPluginKeepsTheKeysOfTheFramework() {
        Plugin plugin = TestPlugin.enabled();
        MetadataRegistry registry = new MetadataRegistry(new MarkerRegistry());
        registry.register(plugin, key(Codecs.STRING));

        registry.retire(plugin);
        registry.purge();

        assertEquals(List.of(ReplayMarkers.KEY.key()),
                registry.keys().stream().map(ReplayMetadataKey::key).toList());
    }

    private static ReplayMetadataKey<String> key(Codec<String> codec) {
        return ReplayMetadataKey.of(Key.key("example:arena"), String.class, codec, CAPABILITIES);
    }
}
