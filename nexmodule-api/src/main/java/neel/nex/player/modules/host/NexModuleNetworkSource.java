package neel.nex.player.modules.host;

import android.content.Context;

import java.util.List;

/** 5.3 (contract v1, additive; declare "minHost": 79): a module that
 *  adds rows to the Network list, under the saved SMB servers, and
 *  supplies the contents of the folders under them. The host shows
 *  those folders in its own browser, read-only (no copy, move, delete
 *  or rename). Needs "lan-media" in the manifest's permissions, and its
 *  feature on; otherwise the host ignores it. Every installed module
 *  that qualifies adds its rows. All calls on the main thread; a module
 *  that throws is skipped. */
public interface NexModuleNetworkSource extends NexModule {
    /** Manifest feature that switches this module's rows; null = none. */
    String networkFeature();

    /** The Network list came on screen (true) or left it (false).
     *  Start and stop any searching here. */
    void onNetworkVisible(Context context, boolean visible);

    /** Rows to show now. Must be quick: no I/O. Call
     *  ModuleHost.refreshNetworkRows() when they change. */
    List<NetworkRow> networkRows(Context context);

    /** Lists a folder under one of this module's rows: a row's
     *  folderUri or a folder entry's uri. */
    void listFolder(Context context, String folderUri, ModuleHost.LanListCallback callback);

    /** The user chose Forget on one of this module's rows. */
    void onForgetRow(Context context, String rowId);

    /** One Network row: {@code subtitle} is the small line under the
     *  title (e.g. "DLNA · Not found"); {@code folderUri} is listed with
     *  listFolder when the row is tapped. */
    final class NetworkRow {
        public final String id, title, subtitle, folderUri;
        public NetworkRow(String id, String title, String subtitle, String folderUri) {
            this.id = id; this.title = title; this.subtitle = subtitle; this.folderUri = folderUri;
        }
    }
}
