/**
 * What plugins add to recordings: content the server itself knows nothing
 * about, such as packet NPCs, holograms or the sidebar of a packet library.
 * A contribution is a value: its full state goes into checkpoints and its
 * changes into the stream, so that a seek shows the same as playing through.
 */
@org.jspecify.annotations.NullMarked
package dev.voldechse.replayframework.api.contribution;
