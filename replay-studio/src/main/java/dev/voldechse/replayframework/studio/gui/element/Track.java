package dev.voldechse.replayframework.studio.gui.element;

import dev.voldechse.replayframework.studio.gui.Row;

/**
 * Values in one track: a bar behind all of them, the chosen one set into it, and thin dividers
 * between the others. The images are drawn from a carrier row, the line above the labels.
 */
public final class Track {

    private Track() {
    }

    /**
     * @param carrier the line above the labels, which holds the images
     * @param labels the line with the values, whose segments from {@code first} on are the values
     * @param first index of the first value
     * @param chosen index of the chosen value
     * @return the carrier with the images
     */
    public static Row on(Row carrier, Row labels, int first, int chosen) {
        int last = labels.segments().size() - 1;
        Row out = carrier.withBar("tabo", labels, first, last, 0).withBar("tab", labels, chosen, chosen, 0);
        for (int i = first; i < last; i++) {
            // No divider where the chosen value starts or ends.
            if (i != chosen && i + 1 != chosen) {
                out = out.withMark("tabd", labels, i);
            }
        }
        return out;
    }
}
