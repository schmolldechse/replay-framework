package dev.voldechse.replayframework.studio.resourcepack;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

/**
 * Stable mapping between Studio UI assets and their resource-pack keys.
 */
public enum StudioPackAsset {
    /** Playback start icon. */
    PLAY("play", "replay_studio:play", "assets/replay_studio/textures/item/play.png", 0xE100),
    /** Playback pause icon. */
    PAUSE("pause", "replay_studio:pause", "assets/replay_studio/textures/item/pause.png", 0xE101),
    /** Playback restart icon. */
    RESTART("restart", "replay_studio:restart", "assets/replay_studio/textures/item/restart.png", 0xE102),
    /** Rewind icon. */
    REWIND("rewind", "replay_studio:rewind", "assets/replay_studio/textures/item/rewind.png", 0xE103),
    /** Forward icon. */
    FORWARD("forward", "replay_studio:forward", "assets/replay_studio/textures/item/forward.png", 0xE104),
    /** 0.25x speed icon. */
    SPEED_0_25("speed_0_25", "replay_studio:speed_0_25", "assets/replay_studio/textures/item/speed_0_25.png", 0xE105),
    /** 0.5x speed icon. */
    SPEED_0_5("speed_0_5", "replay_studio:speed_0_5", "assets/replay_studio/textures/item/speed_0_5.png", 0xE106),
    /** 1x speed icon. */
    SPEED_1("speed_1", "replay_studio:speed_1", "assets/replay_studio/textures/item/speed_1.png", 0xE107),
    /** 2x speed icon. */
    SPEED_2("speed_2", "replay_studio:speed_2", "assets/replay_studio/textures/item/speed_2.png", 0xE108),
    /** 4x speed icon. */
    SPEED_4("speed_4", "replay_studio:speed_4", "assets/replay_studio/textures/item/speed_4.png", 0xE109),
    /** Leave-viewer icon. */
    LEAVE("leave", "replay_studio:leave", "assets/replay_studio/textures/item/leave.png", 0xE10A),
    /** Selection frame glyph. */
    SELECTION_FRAME("selection_frame", null, null, 0xE10B),
    /** Timeline background glyph. */
    TIMELINE_BACKGROUND("timeline_background", null, null, 0xE10C),
    /** Timeline progress glyph. */
    TIMELINE_PROGRESS("timeline_progress", null, null, 0xE10D),
    /** Buffer indicator glyph. */
    BUFFER_INDICATOR("buffer_indicator", null, null, 0xE10E);

    static {
        Set<Integer> codePoints = new HashSet<>();
        for (StudioPackAsset asset : values()) {
            if (!codePoints.add(asset.glyphCodePoint)) {
                throw new ExceptionInInitializerError("Duplicate Studio Pack glyph codepoint");
            }
            if (asset.itemModelKey != null && !asset.itemModelKey.startsWith("replay_studio:")) {
                throw new ExceptionInInitializerError("Studio item model key must use replay_studio namespace");
            }
            if (asset.itemTexturePath != null && !asset.itemTexturePath.startsWith("assets/replay_studio/")) {
                throw new ExceptionInInitializerError("Studio texture path must use replay_studio namespace");
            }
        }
        if (codePoints.size() != 15) {
            throw new ExceptionInInitializerError("Studio Pack must define exactly 15 glyphs");
        }
    }

    private final String assetId;
    private final String itemModelKey;
    private final String itemTexturePath;
    private final int glyphCodePoint;

    StudioPackAsset(String assetId, String itemModelKey, String itemTexturePath, int glyphCodePoint) {
        this.assetId = assetId;
        this.itemModelKey = itemModelKey;
        this.itemTexturePath = itemTexturePath;
        this.glyphCodePoint = glyphCodePoint;
    }

    /**
     * Returns the stable logical asset identifier.
     *
     * @return namespaced-independent asset identifier
     */
    public String assetId() {
        return assetId;
    }

    /**
     * Returns the Minecraft item model key when this asset is an item icon.
     *
     * @return optional namespaced item model key
     */
    public Optional<String> itemModelKey() {
        return Optional.ofNullable(itemModelKey);
    }

    /**
     * Returns the classpath texture path when this asset is an item icon.
     *
     * @return optional resource-pack texture path
     */
    public Optional<String> itemTexturePath() {
        return Optional.ofNullable(itemTexturePath);
    }

    /**
     * Returns the private-use Unicode codepoint for this asset.
     *
     * @return glyph codepoint
     */
    public int glyphCodePoint() {
        return glyphCodePoint;
    }

    /**
     * Returns a one-codepoint Java string suitable for Adventure components.
     *
     * @return text containing this asset's glyph
     */
    public String glyphText() {
        return new String(Character.toChars(glyphCodePoint));
    }
}
