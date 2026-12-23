package neel.nex.player.modules.host;

import android.app.Activity;

import java.util.List;

/** 5.1 (contract v1, additive; declare "minHost"): optional interface
 *  for a module's entry class that adds rows to the subtitle column of
 *  the player's Audio &amp; Subtitles panel (e.g. "Download subtitles").
 *  The manifest must declare the "player-controls" permission, or the
 *  host ignores the interface. Phones only (TV loads no modules).
 *
 *  Each row is tied to one of the module's manifest "features": the
 *  host shows it only while the user has that feature switched on.
 *  Calls come on the main thread; a module that throws is skipped. */
public interface NexModuleTrackActions extends NexModule {

    /** One row under the subtitle tracks. */
    final class TrackAction {
        public final String id, label, featureId;
        /** @param id        [a-z0-9_-]{1,32}, unique in the module
         *  @param label     row text, at most 40 characters shown
         *  @param featureId manifest feature that switches it on/off */
        public TrackAction(String id, String label, String featureId) {
            this.id = id; this.label = label; this.featureId = featureId;
        }
    }

    /** Rows to add under the subtitle column (may be empty). */
    List<TrackAction> subtitleActions();

    /** One of this module's rows was tapped; the panel has closed. */
    void onTrackAction(Activity player, String actionId);
}
