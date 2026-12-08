# Dialog kit

The package `studio.dialog` of Replay Studio. It uses Paper only and refers to nothing
else of Studio or the framework, so it can be copied into another project.

It has two levels:

- **Dialogs**: fluent builders for the dialogs the client knows. No resource
  pack needed.
- **Screens**: an own look, a menu on the left and content on the right,
  drawn with a resource pack generated from your images. Vanilla textures are not touched.

## Dialogs

```java
Dialogs.confirm(Component.translatable("myplugin.delete.title"))
        .text(Component.translatable("myplugin.delete.warning"))
        .yes(Button.run(Component.translatable("myplugin.delete.confirm"), click -> delete(click.player())))
        .no(Button.close(Component.translatable("gui.cancel")))
        .show(player);
```

A form is a dialog with inputs; the click reads their values:

```java
Dialogs.confirm(Component.translatable("myplugin.search.title"))
        .textInput("name", Component.translatable("myplugin.search.name"))
        .toggle("mine", Component.translatable("myplugin.search.mine"), false)
        .slider("days", Component.translatable("myplugin.search.days"), 1, 30, 1)
        .yes(Button.run(Component.translatable("myplugin.search.title"),
                click -> search(click.player(), click.text("name"), click.bool("mine"))))
        .show(player);
```

| Builder | Dialog |
|---|---|
| `Dialogs.bare` | content without any button |
| `Dialogs.notice` | a message with one button |
| `Dialogs.confirm` | two buttons |
| `Dialogs.menu` | a grid of buttons |
| `Dialogs.index` | one button per dialog |
| `Dialogs.links` | the server's links |

Content: `text`, `item`. Inputs: `textInput`, `toggle`, `slider`, `choice`.
Buttons: `close`, `run`, `command`, `link`, `copy`, `event`. Behavior:
`closeWithEscape`, `pause`, `afterClick`, `externalTitle`. `body(...)` and
`input(...)` accept Paper's own objects, and `build()` returns Paper's
`Dialog`.

## Screens

A screen draws the state of one player. Every click draws it again.

```java
public final class Counter implements Screen<Integer> {

    public Integer initialState(Player player) {
        return 0;
    }

    public ComponentLike title(Integer count) {
        return Component.translatable("myplugin.counter.title");
    }

    public ComponentLike closeLabel(Integer count) {
        return Component.translatable("myplugin.close");
    }

    public void render(Integer count, Canvas canvas, ScreenClick.Actions<Integer> actions) {
        canvas.menu().header(Component.translatable("myplugin.counter.menu"));
        canvas.content()
                .header(Component.translatable("myplugin.counter.value", Component.text(count)))
                .button(Component.translatable("myplugin.counter.more"), actions.change(current -> current + 1))
                .footer(Component.translatable("myplugin.counter.back"), ScreenClick::back);
    }
}
```

```java
Screens screens = new Screens(plugin, LayoutSpec.load(plugin.getResource("dialog-layout.properties")));
// once the player has loaded your resource pack:
screens.open(player, new Counter());
```

`click.open(other)` goes to another screen, `click.back()` returns with the
state as it was. Translatable components are measured in the player's
language, and rows that are too long are cut.

Limits of the client: pointing at a row shows its tooltip but cannot change
its look, and the title keeps the vanilla style. The close button is the
client's own at the bottom, covered by `close_button.png`: a thin vanilla
edge and the white hover frame remain.

## The pack

Put five files into a folder:

| File | Content |
|---|---|
| `panel.png` | the background; height a multiple of 18 up to 256, width up to 371 |
| `menu_select.png` | marker of a menu row, `menuWidth - 2 * padding` x 16 |
| `close_button.png` | face of the close button, up to the panel width x 16 |
| `row_select.png` | marker of a content row, content width minus `2 * padding` x 16 |
| `layout.properties` | `namespace`, `menuWidth`, `gap`, `padding` |

The generator is `dev.voldechse.replayframework.studio.dialog.pack.DialogPackGenerator`
in `replay-studio-resource-pack`; run it with `<folder> <output>`. Add
`output/pack/` to your resource pack and `output/layout/dialog-layout.properties`
to your plugin jar. `replay-studio-resource-pack/build.gradle.kts` shows this
as a Gradle task.
