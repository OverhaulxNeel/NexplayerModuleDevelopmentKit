package neel.nex.player.modules.host;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** 5.1 (contract v1, additive; declare "minHost"): optional interface
 *  for a module's entry class that adjusts folder listings in the
 *  browser (local, USB and SMB). Used by privacy, metadata and
 *  duplicate-finder modules. The manifest must declare the "listing"
 *  permission (it sees every file name), or the host ignores it.
 *
 *  Called on a background thread once per listing, with the entries'
 *  URIs (file paths, or smb://host/share/path with no login). Keep it
 *  quick: the listing waits for it. A module that throws is skipped. */
public interface NexModuleBrowser extends NexModule {
    /** Manifest feature that switches this module's listing changes
     *  on and off; the host skips the module while it's off. */
    String browserFeature();

    /** URIs (from {@code uris}) to leave out of this listing. */
    Set<String> hideFromListing(List<String> uris);

    /** Short badge per URI (at most 12 characters shown), or null.
     *  The host's own Up next / Resume / Watched badges win. */
    Map<String, String> listingBadges(List<String> uris);
}
