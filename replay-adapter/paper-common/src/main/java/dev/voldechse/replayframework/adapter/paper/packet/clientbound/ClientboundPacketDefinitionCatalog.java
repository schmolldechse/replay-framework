package dev.voldechse.replayframework.adapter.paper.packet.clientbound;

import dev.voldechse.replayframework.adapter.IncompatibleAdapterException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Immutable lookup of one definition for every PLAY packet of an adapter, by name. */
public final class ClientboundPacketDefinitionCatalog<C> {

    private final List<ClientboundPacketDefinition<C>> definitions;
    private final Map<String, ClientboundPacketDefinition<C>> byTypeName;

    public ClientboundPacketDefinitionCatalog(Collection<? extends ClientboundPacketDefinition<C>> definitions) {
        Objects.requireNonNull(definitions, "definitions");
        List<ClientboundPacketDefinition<C>> ordered = new ArrayList<>(definitions.size());
        Map<String, ClientboundPacketDefinition<C>> indexed = new HashMap<>();
        for (ClientboundPacketDefinition<C> definition : definitions) {
            ClientboundPacketDefinition<C> value = Objects.requireNonNull(
                    definition, "definitions contains null");
            ClientboundPacketDefinition<C> duplicate = indexed.putIfAbsent(value.typeName(), value);
            if (duplicate != null) {
                throw new IllegalArgumentException(
                        "duplicate packet definition " + value.typeName());
            }
            ordered.add(value);
        }
        List<String> undeclared = ordered.stream()
                .filter(ClientboundPacketDefinition::recordedFromPlayers)
                .filter(definition -> !definition.recipientCopies().declared())
                .map(ClientboundPacketDefinition::typeName)
                .toList();
        if (!undeclared.isEmpty()) {
            throw new IllegalArgumentException(
                    "packet definitions recorded from players must declare their recipient copies: "
                            + undeclared);
        }
        this.definitions = List.copyOf(ordered);
        this.byTypeName = Map.copyOf(indexed);
    }

    public List<ClientboundPacketDefinition<C>> definitions() {
        return definitions;
    }

    public Optional<ClientboundPacketDefinition<C>> find(String typeName) {
        Objects.requireNonNull(typeName, "typeName");
        return Optional.ofNullable(byTypeName.get(typeName));
    }

    public ClientboundPacketDefinition<C> require(String typeName) {
        return find(typeName).orElseThrow(() -> new IncompatibleAdapterException(
                "Paper PLAY packet has no explicit implementation: " + typeName));
    }
}
