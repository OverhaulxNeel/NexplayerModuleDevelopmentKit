package neel.nex.player.modules.host;

import android.app.Activity;
import android.view.View;

/** 5.1 (contract v1, additive; declare "minHost"): optional interface
 *  for a module's entry class that has settings. The host shows the
 *  view under the module's feature switches, from the Settings pill
 *  on its card on the Modules page, so modules don't each build a
 *  settings screen of their own. Called on the main thread; return
 *  null to show switches only. */
public interface NexModuleSettings extends NexModule {
    View createSettings(Activity activity);
}
