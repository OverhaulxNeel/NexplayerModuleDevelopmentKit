package neel.nex.player.modules.host;

import android.app.Activity;
import android.view.View;

/** 5.2: a module that adds its own part to the file Details screen and
 *  can take over the player's ⋯ → Video information. Needs "media-info"
 *  in the manifest's permissions. One module serves each place: the
 *  first installed one with the permission and that place's feature
 *  on. Called on the main thread. With no such module, or when it
 *  returns null / false or throws, both places are the host's own. */
public interface NexModuleMediaInfo extends NexModule {
    /** Manifest feature that switches the Details part; null = none. */
    String detailsFeature();

    /** Details opened for a video or audio file. {@code uri} is a local
     *  absolute path, or smb://host/share/path with no login, query or
     *  fragment. Return the view to add under the host's rows (it sits
     *  inside the screen's scroll), or null to add nothing. Do slow
     *  work off the main thread and fill the view later. */
    View createDetailsView(Activity activity, String uri, String displayName);

    /** Manifest feature that switches the player takeover; null = none. */
    String videoInfoFeature();

    /** The player's ⋯ → Video information was tapped. Return true when
     *  handled; false shows the host's own dialog. */
    boolean onVideoInfo(Activity player);
}
