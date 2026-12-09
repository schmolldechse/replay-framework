package dev.voldechse.replayframework.studio.pack;

/**
 * The limits of the client's font rendering and the code points this pack gives its glyphs.
 * The plugin draws with the same code points (see {@code studio.gui.layout.Glyphs}).
 */
final class Glyphs {

    /** The client's glyph atlas is this many pixels wide, so no glyph may be larger. */
    static final int ATLAS_PIXELS = 256;
    /** Height of a text line in units. */
    static final int LINE = 9;
    /** Height of a dialog button's label. */
    static final int BUTTON_HEIGHT = 16;
    /** Units from the top of a line to the baseline of its text. */
    static final int TEXT_ASCENT = 7;
    /** Ascent that centres a 16 unit image on a dialog button. */
    static final int BUTTON_ASCENT = 11;
    /** Height of every piece of the playback overlay: a line of text with room above and below. */
    static final int OVERLAY_HEIGHT = 18;
    /** Ascent that puts the text of the action bar 3 units below the top of an overlay piece. */
    static final int OVERLAY_ASCENT = 10;

    /** Invisible but clickable glyphs of 2^bit units, bits 0 to 7. */
    static final int FILL = 0xE010;
    /** Spaces of 2^bit units forward, bits 0 to 9. */
    static final int FORWARD = 0xE100;
    /** Spaces of 2^bit units back, bits 0 to 9. */
    static final int BACK = 0xE120;
    /** The first code point of the images; each tile takes the next. */
    static final int FIRST_IMAGE = 0xE200;

    private Glyphs() {
    }

    /** The character as the six ASCII characters that JSON and properties files both read. */
    static String escape(int character) {
        return String.format("\\u%04X", character);
    }
}
