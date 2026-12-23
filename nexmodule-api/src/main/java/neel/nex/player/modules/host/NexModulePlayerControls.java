package neel.nex.player.modules.host;

import android.app.Activity;

import java.util.List;

/** 5.1 (contract v1, additive; declare "minHost"): optional interface
 *  for a module's entry class that adds controls to the video player.
 *  Existing modules don't implement it and are unaffected. The
 *  manifest must declare the "player-controls" permission, or the
 *  host ignores the interface.
 *
 *  Every slot is tied to one of the module's manifest "features": the
 *  host calls a slot only while the user has that feature switched on,
 *  so a module can't bypass the switch. All calls come on the main
 *  thread; a module that throws is skipped, never crashes playback. */
public interface NexModulePlayerControls extends NexModule {
    int SIDE_LEFT = 0, SIDE_RIGHT = 1;
    int PHASE_START = 0, PHASE_MOVE = 1, PHASE_END = 2;

    /** Feature id that gates one-finger vertical swipes on this half
     *  of the video, or null if the module doesn't handle that side. */
    String playerDragFeature(int side);

    /** A vertical swipe on a side this module handles. {@code fraction}
     *  is the upward travel since the finger went down, in video
     *  heights (-1..1). Swipes start more than 48 dp from the screen
     *  edges and never while the player is locked. */
    void onPlayerDrag(Activity player, int side, int phase, float fraction);

    /** The player's own tool-row buttons a module button may take
     *  the place of (see {@link ToolButton#replaces}). */
    String TOOL_LOCK = "lock", TOOL_ASPECT = "aspect", TOOL_SPEED = "speed",
           TOOL_SLEEP = "sleep", TOOL_ROTATE = "rotate";

    /** One button on the player's tool row. */
    final class ToolButton {
        public final String id, label, iconAsset, featureId;
        /** One of the TOOL_* ids, or null. A replacing button sits in
         *  that player button's exact place and hides it while the
         *  feature is on; with no iconAsset it wears the player's own
         *  icon. One module per player button (the first wins); a
         *  button naming an unknown or taken one is not shown. A button
         *  that replaces nothing goes after the player's own buttons. */
        public final String replaces;
        /** @param id        [a-z0-9_-]{1,32}, unique in the module
         *  @param label     shown to TalkBack and as a tooltip
         *  @param iconAsset a signed assets/ PNG in the .nx (white
         *                   glyph; the host tints it like its own)
         *  @param featureId manifest feature that switches it on/off */
        public ToolButton(String id, String label, String iconAsset, String featureId) {
            this(id, label, iconAsset, featureId, null);
        }
        /** @param replaces  a TOOL_* id; iconAsset may then be null */
        public ToolButton(String id, String label, String iconAsset, String featureId,
                          String replaces) {
            this.id = id; this.label = label;
            this.iconAsset = iconAsset; this.featureId = featureId;
            this.replaces = replaces;
        }
    }

    /** Buttons to add to the player's tool row (may be empty). */
    List<ToolButton> playerToolButtons();

    /** One of this module's tool buttons was tapped. */
    void onToolButton(Activity player, String buttonId);
}
