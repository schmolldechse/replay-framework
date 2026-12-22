package dev.voldechse.replayframework.studio.command;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.mojang.brigadier.tree.CommandNode;
import dev.voldechse.replayframework.studio.permission.StudioPermission;
import dev.voldechse.replayframework.studio.plugin.TestPlugin;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.bukkit.command.CommandSender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockbukkit.mockbukkit.MockBukkit;

/** What each permission opens in the command tree, and that nothing opens without one. */
class ReplayCommandPermissionTest {

    @TempDir
    Path folder;

    private CommandNode<CommandSourceStack> tree;

    @BeforeEach
    void setUp() {
        tree = new ReplayCommand(TestPlugin.enabled(MockBukkit.mock(), "ReplayStudio", folder), () -> null).buildTree();
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    @Test
    void everyAbilityOpensItsCommandsAndNoOther() {
        assertEquals(Set.of(), openTo());
        assertEquals(Set.of("list", "info"), openTo(StudioPermission.LIST));
        assertEquals(Set.of(), openTo(StudioPermission.LIST_UNAVAILABLE));
        assertEquals(Set.of("play", "pause", "resume", "restart", "seek", "marker", "forward", "rewind", "speed",
                "leave"), openTo(StudioPermission.PLAY));
        assertEquals(Set.of("record start"), openTo(StudioPermission.RECORD_START));
        assertEquals(Set.of("record stop"), openTo(StudioPermission.RECORD_STOP));
        assertEquals(Set.of("delete"), openTo(StudioPermission.DELETE));
        assertEquals(Set.of("metadata get", "metadata history"), openTo(StudioPermission.METADATA_READ));
        assertEquals(Set.of("metadata set", "metadata remove"), openTo(StudioPermission.METADATA_WRITE));
        assertEquals(Set.of("report"), openTo(StudioPermission.REPORT));
        assertEquals(Set.of("inspect"), openTo(StudioPermission.INSPECT));
        assertEquals(Set.of("debug"), openTo(StudioPermission.DEBUG));
    }

    /** The editor shows the values it lets a browser change. */
    @Test
    void theEditorNeedsToReadAndToWrite() {
        assertEquals(Set.of("edit", "metadata get", "metadata history", "metadata set", "metadata remove"),
                openTo(StudioPermission.METADATA_READ, StudioPermission.METADATA_WRITE));
    }

    /** The commands a sender with exactly these permissions can use. */
    private Set<String> openTo(StudioPermission... held) {
        Set<String> nodes = EnumSet.allOf(StudioPermission.class).stream()
                .filter(Set.of(held)::contains).map(StudioPermission::node).collect(Collectors.toSet());
        CommandSender sender = answering(CommandSender.class, "hasPermission", argument -> nodes.contains(argument));
        CommandSourceStack source = answering(CommandSourceStack.class, "getSender", argument -> sender);
        Set<String> open = new TreeSet<>();
        for (CommandNode<CommandSourceStack> command : tree.getChildren()) {
            boolean group = command.getName().equals("record") || command.getName().equals("metadata");
            if (!command.canUse(source)) {
                continue;
            }
            if (!group) {
                open.add(command.getName());
                continue;
            }
            command.getChildren().stream().filter(child -> child.canUse(source))
                    .forEach(child -> open.add(command.getName() + " " + child.getName()));
        }
        return open;
    }

    private static <T> T answering(Class<T> type, String method, java.util.function.Function<Object, Object> answer) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type},
                (proxy, called, arguments) -> called.getName().equals(method)
                        ? answer.apply(arguments == null ? null : arguments[0])
                        : null));
    }
}
