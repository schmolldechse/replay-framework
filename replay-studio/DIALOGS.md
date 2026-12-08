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
        canvas.region("menu").header(Component.translatable("myplugin.counter.menu"));
        canvas.region("content")
                .header(Component.translatable("myplugin.counter.value", Component.text(count)))
                .add(Entry.of(Component.translatable("myplugin.counter.more"),
                        actions.change(current -> current + 1)))
                .footer(Entry.of(Component.translatable("myplugin.counter.back"), ScreenClick::back));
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

### Elements

| Element | What it is |
|---|---|
| `Text` | plain text |
| `Entry` | a clickable row; `selected`, `tooltip`, `indented` |
| `Toggle` | a switch |
| `Stepper` | a number with `-` and `+` |
| `Pager` | previous and next page |

An element of your own implements `Element` and returns `Row`s. A row is a
list of segments side by side, each with its own width and click.

`new Screens(plugin, spec, new Theme(textColor, clickableColor))` changes the
colours of texts that name none.

## The pack

Put into a folder:

| File | Content |
|---|---|
| `panel.png` | the background; height a multiple of 18 up to 256, width up to 371 |
| `close_button.png` | face of the close button, up to the panel width x 16 |
| one marker per region | marks a selected row; `region width - 2 * padding` x 16 |
| `layout.properties` | `namespace`, `padding`, `regions` and per region `x`, `width`, `marker` |

```properties
namespace=myplugin
padding=5
regions=menu,content
menu.x=0
menu.width=100
menu.marker=menu_select.png
content.x=104
content.width=200
content.marker=row_select.png
```

Regions are named as you like and lie side by side, from left to right.

The generator is `dev.voldechse.replayframework.studio.dialog.pack.DialogPackGenerator`
in `replay-studio-resource-pack`; run it with `<folder> <output>`. Add
`output/pack/` to your resource pack and `output/layout/dialog-layout.properties`
to your plugin jar. `replay-studio-resource-pack/build.gradle.kts` shows this
as a Gradle task.
