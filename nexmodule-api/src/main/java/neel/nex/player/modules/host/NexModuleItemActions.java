package neel.nex.player.modules.host;

import android.app.Activity;

import java.util.List;

/** 5.2 (contract v1, additive; declare "minHost": 78): optional
 *  interface for a module's entry class that adds rows, each with its
 *  own icon, to the ⋮ menu of files and folders in the browser (local,
 *  USB and SMB). Existing modules don't implement it and are
 *  unaffected; the older {@link NexModule#itemMenuLabel()} row keeps
 *  working as before.
 *
 *  The manifest must declare the "item-actions" permission (the module
 *  sees the name and path of items you open its menu on), or the host
 *  ignores this interface. Every action is tied to one of the module's
 *  manifest "features" and shows only while it is switched on. All
 *  calls come on the main thread; a module that throws is skipped. */
public interface NexModuleItemActions extends NexModule {

    /** One row in the item ⋮ menu. */
    final class ItemAction {
        public final String id, label, iconAsset, featureId;
        /** Where the row shows: on files, on folders, or both. */
        public final boolean files, folders;

        /** @param id        [a-z0-9_-]{1,32}, unique in the module
         *  @param label     row text
         *  @param iconAsset a signed assets/ PNG in the .nx (white glyph;
         *                   the host tints it like its own), or null for
         *                   the generic module icon
         *  @param featureId manifest feature that switches it on/off */
        public ItemAction(String id, String label, String iconAsset, String featureId,
                          boolean files, boolean folders) {
            this.id = id; this.label = label; this.iconAsset = iconAsset;
            this.featureId = featureId; this.files = files; this.folders = folders;
        }
    }

    /** Rows to add (may be empty). Asked each time a menu opens. */
    List<ItemAction> itemActions();

    /** One of this module's rows was tapped. {@code uri} is a local
     *  absolute path, or smb://host/share/path with no login, query or
     *  fragment. Call {@code onDone} if the listing should refresh. */
    void onItemAction(Activity activity, String actionId, String uri,
                      boolean isDirectory, String displayName, Runnable onDone);
}
