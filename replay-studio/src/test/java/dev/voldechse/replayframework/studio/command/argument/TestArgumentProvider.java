package dev.voldechse.replayframework.studio.command.argument;

import com.mojang.brigadier.arguments.ArgumentType;
import io.papermc.paper.command.brigadier.argument.VanillaArgumentProviderMock;
import io.papermc.paper.command.brigadier.argument.resolvers.BlockPositionResolver;
import io.papermc.paper.command.brigadier.argument.resolvers.PlayerProfileListResolver;
import java.util.UUID;
import net.kyori.adventure.key.Key;
import org.bukkit.World;

/**
 * The argument types of the command tree that MockBukkit does not have, so
 * that a test can build the tree. Paper finds this class as a service.
 */
public final class TestArgumentProvider extends VanillaArgumentProviderMock {

    @Override
    public ArgumentType<PlayerProfileListResolver> playerProfiles() {
        return unparsed();
    }

    @Override
    public ArgumentType<BlockPositionResolver> blockPosition() {
        return unparsed();
    }

    @Override
    public ArgumentType<World> world() {
        return unparsed();
    }

    @Override
    public ArgumentType<UUID> uuid() {
        return unparsed();
    }

    @Override
    public ArgumentType<Key> key() {
        return unparsed();
    }

    private static <T> ArgumentType<T> unparsed() {
        return reader -> {
            throw new UnsupportedOperationException("the tests look at the command tree and parse no command");
        };
    }
}
