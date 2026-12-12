package dev.voldechse.replayframework.studio.gui;

/** The look of a button below the panel; the pack holds an image of each, named {@code btn_<style>_<width>}. */
public enum ButtonStyle {
    PLAIN, PRIMARY, DANGER;

    public String image(int width) {
        return "btn_" + name().toLowerCase(java.util.Locale.ROOT) + "_" + width;
    }
}
