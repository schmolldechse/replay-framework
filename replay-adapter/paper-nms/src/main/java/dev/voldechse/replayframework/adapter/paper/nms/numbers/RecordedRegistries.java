package dev.voldechse.replayframework.adapter.paper.nms.numbers;

import dev.voldechse.replayframework.api.replay.content.MissingEntry;
import dev.voldechse.replayframework.format.manifest.PayloadNumbers;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.stream.Stream;
import net.kyori.adventure.key.Key;
import net.minecraft.core.Holder;
import net.minecraft.core.IdMap;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;

/**
 * The registries of this server under the numbers of a replay: a packet that
 * is decoded with them holds the entries of this server that have the recorded
 * names, and can be sent on as if it came from here.
 *
 * <p>An entry this server lacks is replaced by its {@link StandIns stand-in}.
 * Without one it is a holder that has a name and no value, which
 * {@link MissingEntryFilter} takes out again. Both are reported.</p>
 *
 * <p>Packets find a registry's numbers through {@link Registry#asHolderIdMap()}.
 * Only that method differs from the registry of the server, so a proxy stands
 * before it instead of a class that would repeat some forty others. It also
 * sees the names that text and block data ask for: those that are missing are
 * reported, and a reader that wants the recorded names gets them.</p>
 */
public final class RecordedRegistries implements RegistryAccess {

    private static final Method NUMBERS;

    static {
        try {
            NUMBERS = Registry.class.getMethod("asHolderIdMap");
        } catch (NoSuchMethodException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    private final RegistryAccess server;
    private final Map<String, Registry<?>> renumbered = new HashMap<>();
    private final boolean standIns;
    private final Consumer<MissingEntry> missing;
    private final Set<MissingEntry> reported = ConcurrentHashMap.newKeySet();
    private final ThreadLocal<Boolean> nameOnly = ThreadLocal.withInitial(() -> false);
    private boolean complete = true;

    private RecordedRegistries(
            RegistryAccess server, PayloadNumbers recorded, boolean standIns, Consumer<MissingEntry> missing) {
        this.server = Objects.requireNonNull(server, "server");
        this.standIns = standIns;
        this.missing = Objects.requireNonNull(missing, "missing");
        server.registries().forEach(entry -> {
            String name = entry.key().identifier().toString();
            List<String> names = recorded.registries().get(name);
            if (names != null && !names.equals(ServerNumbers.names(entry.value()))) {
                renumbered.put(name, renumber(name, entry.value(), names));
            }
        });
    }

    /**
     * The registries for a reader that shows the replay.
     *
     * @param missing receives every missing entry a packet refers to, once
     */
    public static RecordedRegistries shown(
            RegistryAccess server, PayloadNumbers recorded, Consumer<MissingEntry> missing) {
        return new RecordedRegistries(server, recorded, true, missing);
    }

    /** The registries for a reader that wants the recorded names, also of what is missing here. */
    public static RecordedRegistries named(RegistryAccess server, PayloadNumbers recorded) {
        return new RecordedRegistries(server, recorded, false, entry -> { });
    }

    /** Whether this server has every entry of the recording. */
    public boolean complete() {
        return complete;
    }

    /** Whether a registry has other numbers here than in the recording. */
    boolean renumbers(ResourceKey<? extends Registry<?>> registry) {
        return renumbered.containsKey(registry.identifier().toString());
    }

    /** Whether this thread was given a holder without a value since it last asked. */
    boolean takeNameOnly() {
        boolean met = nameOnly.get();
        nameOnly.remove();
        return met;
    }

    @Override
    @SuppressWarnings("unchecked")
    public <E> Optional<Registry<E>> lookup(ResourceKey<? extends Registry<? extends E>> registry) {
        Registry<?> found = renumbered.get(registry.identifier().toString());
        return found == null ? server.lookup(registry) : Optional.of((Registry<E>) found);
    }

    @Override
    public Stream<RegistryEntry<?>> registries() {
        return server.registries();
    }

    private void report(MissingEntry entry) {
        if (reported.add(entry)) {
            missing.accept(entry);
        }
    }

    @SuppressWarnings("unchecked")
    private <T> Registry<T> renumber(String name, Registry<T> registry, List<String> names) {
        Numbers<T> numbers = new Numbers<>(name, registry, names);
        InvocationHandler handler = (proxy, method, arguments) -> {
            if (method.equals(NUMBERS)) {
                return numbers;
            }
            if (arguments != null && arguments.length == 1 && method.getName().equals("get")) {
                Optional<Holder<T>> asked = numbers.askedFor(arguments[0]);
                if (asked.isPresent() && !standIns) {
                    return asked;
                }
            }
            try {
                return method.invoke(registry, arguments);
            } catch (InvocationTargetException failure) {
                throw failure.getCause();
            }
        };
        return (Registry<T>) Proxy.newProxyInstance(
                Registry.class.getClassLoader(), new Class<?>[] {Registry.class}, handler);
    }

    /** The recorded numbers of one registry. */
    private final class Numbers<T> implements IdMap<Holder<T>> {

        private final ResourceKey<? extends Registry<T>> registry;
        private final List<Holder<T>> holders;
        private final Map<ResourceKey<T>, Integer> numbers = new HashMap<>();
        private final Map<Integer, MissingEntry> absent = new HashMap<>();

        private Numbers(String registryName, Registry<T> registry, List<String> names) {
            this.registry = registry.key();
            this.holders = new ArrayList<>(names.size());
            for (String name : names) {
                ResourceKey<T> key = ResourceKey.create(registry.key(), Identifier.parse(name));
                numbers.put(key, holders.size());
                Optional<Holder.Reference<T>> here = registry.get(key.identifier());
                if (here.isEmpty()) {
                    absent.put(holders.size(), new MissingEntry(Key.key(registryName), Key.key(name)));
                    complete = false;
                }
                holders.add(here.or(() -> standIn(registryName, registry))
                        .orElseGet(() -> Holder.Reference.createStandAlone(registry, key)));
            }
        }

        private Optional<Holder.Reference<T>> standIn(String registryName, Registry<T> registry) {
            String name = StandIns.SHOWN.get(registryName);
            return standIns && name != null
                    ? registry.get(Identifier.parse(name)).or(registry::getAny)
                    : Optional.empty();
        }

        @Override
        public Holder<T> byId(int id) {
            if (id < 0 || id >= holders.size()) {
                return null;
            }
            Holder<T> holder = holders.get(id);
            MissingEntry entry = absent.get(id);
            if (entry != null) {
                if (!holder.isBound()) {
                    nameOnly.set(true);
                }
                report(entry);
            }
            return holder;
        }

        /** The holder of a missing entry that data names instead of numbering it. */
        private Optional<Holder<T>> askedFor(Object name) {
            Integer number = switch (name) {
                case ResourceKey<?> key -> numbers.get(key);
                case Identifier identifier -> numbers.get(ResourceKey.create(registry, identifier));
                default -> null;
            };
            if (number == null || !absent.containsKey(number)) {
                return Optional.empty();
            }
            report(absent.get(number));
            return Optional.of(holders.get(number));
        }

        @Override
        public int getId(Holder<T> holder) {
            return holder.unwrapKey().map(key -> numbers.getOrDefault(key, DEFAULT)).orElse(DEFAULT);
        }

        @Override
        public int size() {
            return holders.size();
        }

        @Override
        public Iterator<Holder<T>> iterator() {
            return holders.iterator();
        }
    }
}
