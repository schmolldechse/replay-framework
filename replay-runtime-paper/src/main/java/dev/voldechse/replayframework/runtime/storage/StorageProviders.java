package dev.voldechse.replayframework.runtime.storage;

import dev.voldechse.replayframework.core.artifact.ReplayStores;
import dev.voldechse.replayframework.runtime.config.ConfigurationException;
import dev.voldechse.replayframework.runtime.config.ReplayRuntimeConfiguration;
import dev.voldechse.replayframework.storage.ReplayStorage;
import dev.voldechse.replayframework.storage.provider.StorageProvider;
import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.ServiceLoader;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;

/** The kinds of stores this runtime can open, by the {@code type} that selects them. */
public final class StorageProviders {
    private final Map<String, StorageProvider> providers = new TreeMap<>();

    private StorageProviders(Iterable<StorageProvider> found) {
        for (StorageProvider provider : found) {
            StorageProvider other = providers.putIfAbsent(provider.type(), provider);
            if (other != null) {
                throw new IllegalStateException("two storage providers have the type " + provider.type()
                        + ": " + other.getClass().getName() + " and " + provider.getClass().getName());
            }
        }
    }

    /**
     * Finds the providers named in {@code META-INF/services}.
     *
     * @param loader the class loader of the framework
     */
    public static StorageProviders load(ClassLoader loader) {
        return new StorageProviders(ServiceLoader.load(StorageProvider.class, loader));
    }

    /** The provider of a type, which may be written in any case. */
    public Optional<StorageProvider> find(String type) {
        return Optional.ofNullable(providers.get(type.toLowerCase(Locale.ROOT)));
    }

    /** Every known type. */
    public SortedSet<String> types() {
        return new TreeSet<>(providers.keySet());
    }

    /**
     * Opens every configured store without contacting it.
     *
     * @param settings the stores of the configuration
     * @param dataDirectory the plugin data directory
     * @throws ConfigurationException naming the store whose settings do not fit together
     */
    public static ReplayStores open(ReplayRuntimeConfiguration.StorageSettings settings, Path dataDirectory) {
        Map<String, ReplayStorage> opened = new LinkedHashMap<>();
        try {
            settings.stores().forEach((name, store) -> opened.put(name, open(name, store, dataDirectory)));
            return new ReplayStores(opened, settings.active());
        } catch (RuntimeException failure) {
            for (ReplayStorage storage : opened.values()) {
                try {
                    storage.close();
                } catch (IOException | RuntimeException closing) {
                    failure.addSuppressed(closing);
                }
            }
            throw failure;
        }
    }

    private static ReplayStorage open(
            String name, ReplayRuntimeConfiguration.StoreSettings store, Path dataDirectory) {
        try {
            return store.provider().open(store.values(), dataDirectory);
        } catch (IllegalArgumentException invalid) {
            throw new ConfigurationException("storage.stores." + name + ": " + invalid.getMessage(), invalid);
        }
    }
}
