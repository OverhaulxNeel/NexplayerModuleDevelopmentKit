package neel.nex.player.modules.host;

import android.app.Activity;
import android.content.Context;

/** Host contract for modules. This interface is the ONLY way a
 *  module talks to the main player: slots (bottom-nav section,
 *  menu entry), play-for-me, file picker, biometric gate, prefs
 *  and biometric. Modules ship as separate .nx files;
 *  the loader hands them an implementation of this
 *  contract; module code never imports main-player classes.
 *  Contract version 1 — additive changes only. The 5.0.14-test
 *  additions (module foreground service, local folder picker,
 *  network state) are additive within v1: no version bump, and
 *  already-installed modules (Vault) keep working because they
 *  only call the methods they were compiled against and never
 *  implement this interface themselves. */
public interface ModuleHost {
    int CONTRACT_VERSION = 1;

    /** Result extra of pickFolder: absolute local folder path. */
    String EXTRA_PICKED_FOLDER = "nex_picked_folder_path";
    /** Result extra of pickFolder: friendly folder title. */
    String EXTRA_PICKED_FOLDER_TITLE = "nex_picked_folder_title";

    /** Progress callback for long module work (encrypt/restore). */
    interface Progress {
        void onProgress(long doneBytes, long totalBytes, double mbPerSec);
    }

    /** Biometric gate result. */
    interface BiometricCallback {
        void onSuccess();
        void onError();
    }

    /** Why a module foreground service is being stopped by the
     *  host: "user" (notification Stop), "timer" (auto-off),
     *  "network" (Wi-Fi changed/lost), "delete" (module removed)
     *  or "system". The module must stop its own work (e.g. close
     *  its server sockets) inside this callback; the host then
     *  drops the notification and locks. Called on a background
     *  thread — never block it for long. */
    interface ServiceEvents {
        void onServiceStopRequested(String reason);
    }

    /** Current Wi-Fi LAN state, resolved fresh on every call.
     *  wifiIp/prefixLength describe the address a LAN server may
     *  bind; ssid may be "" when Android hides it. lan is true
     *  only on a private IPv4 Wi-Fi network. note is a human
     *  explanation when lan is false ("" when usable). */
    final class NetworkState {
        public final boolean wifiConnected;
        public final boolean lan;
        public final String wifiIp;
        public final int prefixLength;
        public final String ssid;
        public final String gateway;
        public final String note;
        public NetworkState(boolean wifiConnected, boolean lan, String wifiIp,
                            int prefixLength, String ssid, String gateway,
                            String note) {
            this.wifiConnected = wifiConnected; this.lan = lan;
            this.wifiIp = wifiIp == null ? "" : wifiIp;
            this.prefixLength = prefixLength;
            this.ssid = ssid == null ? "" : ssid;
            this.gateway = gateway == null ? "" : gateway;
            this.note = note == null ? "" : note;
        }
    }

    /** Host theme palette roles, resolved fresh every open so a
     *  module screen matches the current host theme (White / Dark
     *  / Dimm). Community modules may ignore it and use their own
     *  colours inside their .nx; official modules use it. */
    final class Palette {
        public final int background, surface, text, secondary;
        public final int accent, focus, border, accentSoft, onAccent;
        public Palette(int background, int surface, int text, int secondary,
                       int accent, int focus, int border, int accentSoft,
                       int onAccent) {
            this.background = background; this.surface = surface;
            this.text = text; this.secondary = secondary;
            this.accent = accent; this.focus = focus; this.border = border;
            this.accentSoft = accentSoft; this.onAccent = onAccent;
        }
    }

    /** Current host theme palette for this activity. */
    Palette palette(Activity activity);

    /** A module-supplied app theme (additive, v1; extended
     *  5.0.16-test). The theme maker defines everything here:
     *  palette colours, mode, blur intensity, wallpaper/accent
     *  asset names inside the module's own signed .nx, optional
     *  icon-slot asset names (refresh + bottom-nav tabs; any slot
     *  left "" keeps the host icon), and a launcher-alias choice.
     *  The host applies it app-wide — wallpaper replaces the solid
     *  page, frosted glass cards/nav over it in blur mode (real
     *  RenderEffect blur of the wallpaper layer on API 31+, a
     *  precomputed blurred bitmap below that), opaque palette
     *  cards in solid mode — with a contrast guard so text stays
     *  readable. Removing the theme (or deleting the module)
     *  restores the previous host theme AND the default launcher
     *  icon. The pre-5.0.16 constructor keeps working unchanged
     *  (blur mode, intensity 35, no icon slots, default launcher),
     *  so already-installed theme modules need no rebuild.
     *
     *  Launcher limit, honestly: Android launcher icons must be
     *  resources inside the APK, so a .nx can NEVER supply its
     *  own launcher bitmap. The host predeclares generic alias
     *  slots (default / shuriken / cloud, drawn as host vector +
     *  PNG resources) and the theme only CHOICES among them.
     *  A new launcher shape needs a host update adding a slot. */
    final class ThemeSpec {
        public static final String MODE_BLUR = "blur";
        public static final String MODE_SOLID = "solid";
        public static final String BLUR_FROST = "frost";
        public static final String BLUR_SOFT = "soft";
        public static final String BLUR_DEEP = "deep";
        public static final String LAUNCHER_DEFAULT = "default";
        public static final String LAUNCHER_SHURIKEN = "shuriken";
        public static final String LAUNCHER_CLOUD = "cloud";

        public final String themeId, name;
        public final Palette palette;
        public final String wallpaperAsset, accentAsset;
        public final int cornerRadiusDp;
        /** MODE_BLUR or MODE_SOLID (normalised). */
        public final String mode;
        /** 0 (sharp wallpaper, near-opaque cards) .. 100
         *  (strongly blurred wallpaper layer, glassiest cards).
         *  Ignored in solid mode. */
        public final int blurIntensity;
        /** Optional signed-asset names for host icon slots;
         *  "" keeps the host's own icon for that slot. */
        public final String refreshIconAsset;
        public final String navHomeIconAsset, navVideosIconAsset;
        public final String navNetworkIconAsset, navModulesIconAsset;
        public final String navSettingsIconAsset;
        /** LAUNCHER_* slot choice (normalised). */
        public final String launcherAlias;
        /** BLUR_* style (5.0.18): frost = standard frosted
         *  glass, soft = gentler blur + lighter scrim, deep =
         *  stronger blur + deeper scrim. Blur mode only. */
        public final String blurStyle;
        /** Optional header-logo asset name; "" keeps host logo. */
        public final String headerIconAsset;
        /** Invert the refresh icon colours (dark glyph on dark
         *  wallpaper and vice versa). */
        public final boolean refreshInvert;
        /** Bottom-nav pill colour; 0 = palette surface. */
        public final int navColor;

        public ThemeSpec(String themeId, String name, Palette palette,
                         String wallpaperAsset, String accentAsset,
                         int cornerRadiusDp) {
            this(themeId, name, palette, wallpaperAsset, accentAsset,
                    cornerRadiusDp, MODE_BLUR, 35, "", "", "", "", "", "",
                    LAUNCHER_DEFAULT, BLUR_FROST, "", false, 0);
        }

        private ThemeSpec(String themeId, String name, Palette palette,
                         String wallpaperAsset, String accentAsset,
                         int cornerRadiusDp, String mode, int blurIntensity,
                         String refreshIconAsset, String navHomeIconAsset,
                         String navVideosIconAsset, String navNetworkIconAsset,
                         String navModulesIconAsset, String navSettingsIconAsset,
                         String launcherAlias, String blurStyle,
                         String headerIconAsset, boolean refreshInvert,
                         int navColor) {
            this.themeId = themeId == null ? "" : themeId;
            this.name = name == null ? "" : name;
            this.palette = palette;
            this.wallpaperAsset = norm(wallpaperAsset);
            this.accentAsset = norm(accentAsset);
            this.cornerRadiusDp = cornerRadiusDp;
            this.mode = normalizeMode(mode);
            this.blurIntensity = Math.max(0, Math.min(100, blurIntensity));
            this.refreshIconAsset = norm(refreshIconAsset);
            this.navHomeIconAsset = norm(navHomeIconAsset);
            this.navVideosIconAsset = norm(navVideosIconAsset);
            this.navNetworkIconAsset = norm(navNetworkIconAsset);
            this.navModulesIconAsset = norm(navModulesIconAsset);
            this.navSettingsIconAsset = norm(navSettingsIconAsset);
            this.launcherAlias = normalizeLauncher(launcherAlias);
            this.blurStyle = normalizeBlurStyle(blurStyle);
            this.headerIconAsset = norm(headerIconAsset);
            this.refreshInvert = refreshInvert;
            this.navColor = navColor;
        }

        private static String norm(String s) { return s == null ? "" : s.trim(); }

        public static String normalizeMode(String mode) {
            return MODE_SOLID.equals(norm(mode).toLowerCase(java.util.Locale.ROOT))
                    ? MODE_SOLID : MODE_BLUR;
        }

        public static String normalizeBlurStyle(String style) {
            String v = norm(style).toLowerCase(java.util.Locale.ROOT);
            if (BLUR_SOFT.equals(v) || BLUR_DEEP.equals(v)) return v;
            return BLUR_FROST;
        }

        public static String normalizeLauncher(String alias) {
            // 5.0.21: drawer-icon feature removed entirely.
            // Any stored/requested alias cleans up to default.
            return LAUNCHER_DEFAULT;
        }

        /** Maker-facing builder: only set what the theme defines;
         *  everything else keeps host defaults. */
        public static final class Builder {
            private final String themeId, name;
            private final Palette palette;
            private String wallpaper = "", accent = "";
            private int cornerRadiusDp = 20;
            private String mode = MODE_BLUR;
            private int blurIntensity = 50;
            private String refreshIcon = "", navHomeIcon = "";
            private String navVideosIcon = "", navNetworkIcon = "";
            private String navModulesIcon = "", navSettingsIcon = "";
            private String launcherAlias = LAUNCHER_DEFAULT;
            private String blurStyle = BLUR_FROST;
            private String headerIcon = "";
            private boolean refreshInvert = false;
            private int navColor = 0;

            public Builder(String themeId, String name, Palette palette) {
                this.themeId = themeId; this.name = name; this.palette = palette;
            }
            public Builder wallpaper(String asset) { wallpaper = asset; return this; }
            public Builder accent(String asset) { accent = asset; return this; }
            public Builder cornerRadiusDp(int dp) { cornerRadiusDp = dp; return this; }
            public Builder mode(String mode) { this.mode = mode; return this; }
            public Builder blurIntensity(int v) { blurIntensity = v; return this; }
            public Builder refreshIcon(String asset) { refreshIcon = asset; return this; }
            public Builder navHomeIcon(String asset) { navHomeIcon = asset; return this; }
            public Builder navVideosIcon(String asset) { navVideosIcon = asset; return this; }
            public Builder navNetworkIcon(String asset) { navNetworkIcon = asset; return this; }
            public Builder navModulesIcon(String asset) { navModulesIcon = asset; return this; }
            public Builder navSettingsIcon(String asset) { navSettingsIcon = asset; return this; }
            public Builder launcherAlias(String alias) { launcherAlias = alias; return this; }
            public Builder blurStyle(String style) { blurStyle = style; return this; }
            public Builder headerIcon(String asset) { headerIcon = asset; return this; }
            public Builder refreshInvert(boolean v) { refreshInvert = v; return this; }
            public Builder navColor(int argb) { navColor = argb; return this; }
            public ThemeSpec build() {
                return new ThemeSpec(themeId, name, palette, wallpaper, accent,
                        cornerRadiusDp, mode, blurIntensity, refreshIcon,
                        navHomeIcon, navVideosIcon, navNetworkIcon,
                        navModulesIcon, navSettingsIcon, launcherAlias,
                        blurStyle, headerIcon, refreshInvert, navColor);
            }
        }
    }

    /** Bytes of a signed asset inside this module's own .nx
     *  (assets/<name>), or null when absent. */
    byte[] moduleAsset(String name);
    /** Apply a module theme app-wide. Returns false when the
     *  spec/assets are invalid; previous theme is remembered. */
    boolean applyModuleTheme(Activity activity, ThemeSpec spec);
    /** Remove this module's theme, restoring the previous host
     *  theme. No-op when another theme is active. */
    boolean clearModuleTheme(Activity activity);
    /** Theme id currently applied by a module, or "". */
    String activeModuleThemeId(Activity activity);

    /** Asset slot keys for applyUserTheme's assets map. */
    String SLOT_WALLPAPER = "wallpaper";
    String SLOT_ACCENT = "accent";
    String SLOT_HEADER = "header";
    String SLOT_REFRESH = "refresh";
    String SLOT_NAV_HOME = "navHome";
    String SLOT_NAV_VIDEOS = "navVideos";
    String SLOT_NAV_NETWORK = "navNetwork";
    String SLOT_NAV_MODULES = "navModules";
    String SLOT_NAV_SETTINGS = "navSettings";
    /** User-loaded drawer/home icon image (5.0.19). Android
     *  cannot use it as the app drawer bitmap (alias resources
     *  only); host stores it with the theme, module may offer a
     *  pinned home-screen shortcut wearing it. */
    String SLOT_DRAWER = "drawer";

    /** Apply a theme whose artwork the USER loaded at runtime
     *  (5.0.18, additive v1) instead of signed .nx assets: the
     *  neutral NexPlayer Theme builder hands over image bytes
     *  keyed by the SLOT_* constants. The host validates every
     *  image (type magic, decodable bounds, size/dimension caps,
     *  total cap) and contrast-guards the palette before storing
     *  anything; invalid input refuses the whole theme. Spec
     *  asset-name fields only mark slot presence ("user" when
     *  filled, "" when empty). Removing the theme or deleting
     *  the module restores the previous theme and the default
     *  drawer icon, exactly like a signed theme. */
    boolean applyUserTheme(Activity activity, ThemeSpec spec,
                           java.util.Map<String, byte[]> assets);

    /** Like applyUserTheme, but returns null on success or a
     *  specific human error naming the failing image/colour
     *  (5.0.19, additive v1). Oversized user images are
     *  downscaled/re-encoded by the host instead of refused. */
    String applyUserThemeDetailed(Activity activity, ThemeSpec spec,
                                  java.util.Map<String, byte[]> assets);

    /** Launch the host document picker for ONE image (wallpaper
     *  or icon the user loads themselves). Result Uri arrives
     *  through the module's onActivityResult. */
    void pickImage(Activity activity, int requestCode);

    // ---- slots ----
    /** Attach the host bottom bar with the Modules section active. */
    void attachModulesNav(Activity activity);
    /** Is the Modules section enabled in host settings? */
    boolean modulesEnabled(Activity activity);

    // ---- play-for-me ----
    /** Play a module-served stream in the host player. vault=true
     *  enables FLAG_SECURE + no-history host behaviour. */
    void playForMe(Activity activity, String url, String title, boolean vault);

    // ---- file picker ----
    /** Launch the host document picker for video/audio files. */
    void pickMediaFiles(Activity activity, int requestCode);

    // ---- local folder picker (additive, v1) ----
    /** Launch the host folder picker restricted to local/internal
     *  storage (no SMB/USB tabs). The result arrives through the
     *  module's onActivityResult with EXTRA_PICKED_FOLDER holding
     *  the absolute local path. */
    void pickFolder(Activity activity, int requestCode);

    // ---- network state (additive, v1) ----
    /** Fresh Wi-Fi LAN state for LAN-only module servers. */
    NetworkState networkState(Context context);

    // ---- module foreground service (additive, v1) ----
    /** Start (or replace) this module's foreground service proxy:
     *  dataSync notification with a Stop action, wake + Wi-Fi
     *  locks, optional auto-off timer (minutes, 0 = never) and
     *  Wi-Fi change/loss watching. The module's own work (sockets,
     *  threads) stays in the module; the host only keeps the
     *  process alive and reports stop requests via events.
     *  Returns false when Android refuses the start (e.g. app in
     *  background) — the module must then not claim to be running
     *  in the background. One slot per module id. */
    boolean startModuleService(Context context, String title, String text,
                               int autoOffMinutes, ServiceEvents events);
    /** Update this module's service notification text. */
    boolean updateModuleService(Context context, String title, String text);
    /** Stop this module's service proxy (notification + locks).
     *  Does not call ServiceEvents — the caller owns its work. */
    void stopModuleService(Context context);
    /** Is this module's service proxy currently running? */
    boolean isModuleServiceRunning(Context context);

    // ---- biometric ----
    /** True when biometric authentication can be shown now. */
    boolean biometricAvailable(Activity activity);
    /** Human note when biometric is unavailable ("" when available). */
    String biometricUnavailableNote(Activity activity);
    /** Show the biometric prompt; callback on the main thread. */
    void authenticateBiometric(Activity activity, String title, String subtitle,
                               BiometricCallback callback);

    // ---- feature switches (5.1, additive; declare "minHost") ----
    /** Told when the user flips one of the module's feature
     *  switches. Called on the main thread. */
    interface FeatureEvents {
        void onFeatureToggled(String featureId, boolean enabled);
    }
    /** Whether the user has this feature on. The manifest's
     *  "features" list gives the ids and defaults; an id the manifest
     *  doesn't declare is always off. The host shows the switches
     *  (Modules page, Features pill) and stores the state; it is
     *  wiped when the module is deleted. */
    boolean featureEnabled(Context context, String featureId);
    /** One listener per module; null unregisters. */
    void registerFeatureEvents(FeatureEvents events);

    // ---- video player (5.1, additive; declare "minHost") ----
    // These act only on the player screen (the Activity passed to
    // NexModulePlayerControls callbacks) and return false/-1
    // anywhere else.
    /** Brightness of the player window only, 0..1; a negative value
     *  goes back to the system brightness. The system setting is
     *  never changed, and closing the player ends it. */
    boolean playerSetBrightness(Activity player, float level);
    /** Current player-window brightness 0..1 (the system level when
     *  the window follows it), or -1 if unknown. */
    float playerBrightness(Activity player);
    /** Short message in the player's centre chip ("☀ 62 %"). */
    boolean playerShowChip(Activity player, String text);
    /** Level kinds for playerShowLevel. */
    String LEVEL_BRIGHTNESS = "brightness", LEVEL_VOLUME = "volume";
    /** Small level bar that fills from the bottom, with the kind's
     *  icon and a percentage: brightness on the left edge, volume on
     *  the right. Hides itself shortly after the last call. level is
     *  0..1. False for an unknown kind or off the player screen. */
    boolean playerShowLevel(Activity player, String kind, float level);
    /** Lock or unlock the player's controls: while locked, taps,
     *  pinches, double-tap seeks and module swipes do nothing, and a
     *  tap shows the host's unlock button. */
    boolean playerSetInputLocked(Activity player, boolean locked);
    boolean playerInputLocked(Activity player);

    /** Playback events. Needs "player-events" in the manifest's
     *  permissions (shown on the install warning). URIs never carry a
     *  login, query or fragment: an SMB file arrives as
     *  smb://host/share/path. Called on the main thread; positions at
     *  most once a second. */
    interface PlayerEvents {
        void onStart(String uri, String title, long durationMs);
        void onPosition(long posMs);
        /** completed = the file played to its end. */
        void onStop(long posMs, boolean completed);
    }
    /** Optional: the PlayerEvents object a module registers may also
     *  implement this to get the player screen when a file starts, e.g.
     *  to attach a subtitle it saved for that file. Same permission,
     *  thread and sanitized URI as onStart; called right after it. */
    interface PlayerScreenEvents {
        void onPlayerScreenStart(Activity player, String uri, String title);
    }
    /** 5.1: the module object itself may implement this to hear that
     *  the app opened (each time Home or the launcher is created), only
     *  while Modules are on; may come several times a day, so keep
     *  your own once-a-day / in-flight guard. Called on the main thread: do network
     *  or disk work on your own thread. Carries no data, so it needs no
     *  permission. */
    interface AppEvents {
        void onAppStart(android.content.Context app);
    }
    /** 5.1: ask for the user's attention (true) or drop the request
     *  (false): a red dot on the Modules tab and on this module's card.
     *  Scoped to this module; cleared when it is deleted. False when
     *  context is null. */
    boolean setAttention(android.content.Context context, boolean on);
    /** 5.1: hand an update of NexPlayer ITSELF to Android's installer.
     *  Needs "app-update" in the manifest's permissions. The file must
     *  be inside new File(activity.getFilesDir(), "updates") and must be
     *  this app's package signed with this app's key; any other APK is
     *  refused. Returns null once the system installer opens, else a
     *  plain-words reason (also when "Install unknown apps" still has
     *  to be allowed: Settings opens, tap Install again after). */
    String installAppUpdate(Activity activity, java.io.File apk);
    /** One listener per module; null unregisters. False when the
     *  manifest lacks "player-events". */
    boolean registerPlayerEvents(PlayerEvents events);
    /** Seek the player, clamped to the file; false elsewhere. */
    boolean playerSeek(Activity player, long posMs);
    long playerPosition(Activity player);
    /** Add a subtitle file the module wrote to its own private storage
     *  (.srt .ass .ssa .vtt .sub, at most 5 MiB). Files outside the
     *  app's private files folder (Context.getFilesDir) are refused. */
    boolean playerAddSubtitle(Activity player, java.io.File file, boolean select);

    /** 5.2: one track of a file, as plain data (no libVLC types).
     *  Strings are never null ("" = unknown); numbers are 0 when
     *  unknown or not used by this kind. No HDR field: libVLC 3 does
     *  not report it (profile and codec are given instead). */
    final class Track {
        /** "video", "audio" or "subtitle". */
        public final String kind, codec, language, description;
        public final int profile, level, bitrate;
        public final int width, height, frameRateNum, frameRateDen, sarNum, sarDen, orientation;
        public final int channels, sampleRate;
        public Track(String kind, String codec, String language, String description,
                     int profile, int level, int bitrate,
                     int width, int height, int frameRateNum, int frameRateDen,
                     int sarNum, int sarDen, int orientation,
                     int channels, int sampleRate) {
            this.kind = nz(kind); this.codec = nz(codec);
            this.language = nz(language); this.description = nz(description);
            this.profile = profile; this.level = level; this.bitrate = bitrate;
            this.width = width; this.height = height;
            this.frameRateNum = frameRateNum; this.frameRateDen = frameRateDen;
            this.sarNum = sarNum; this.sarDen = sarDen; this.orientation = orientation;
            this.channels = channels; this.sampleRate = sampleRate;
        }
        private static String nz(String s) { return s == null ? "" : s; }
    }

    /** 5.2: what the host could read about a file. {@code container}
     *  is "" when unknown; durationMs, sizeBytes and bitrate (bits per
     *  second) are 0 when unknown. */
    final class MediaDetails {
        public final String container;
        public final long durationMs, sizeBytes, bitrate;
        public final java.util.List<Track> tracks;
        public MediaDetails(String container, long durationMs, long sizeBytes, long bitrate,
                            java.util.List<Track> tracks) {
            this.container = container == null ? "" : container;
            this.durationMs = durationMs; this.sizeBytes = sizeBytes; this.bitrate = bitrate;
            this.tracks = java.util.Collections.unmodifiableList(tracks == null
                    ? new java.util.ArrayList<>() : new java.util.ArrayList<>(tracks));
        }
    }

    /** 5.2: result of readMediaDetails, on the main thread. Exactly one
     *  of {@code details} and {@code error} (plain words) is non-null. */
    interface DetailsCallback { void onDetails(MediaDetails details, String error); }

    /** 5.2: read a file's details without playing it. Needs
     *  "media-info" in the manifest's permissions. {@code uri} is a
     *  local absolute path, or smb://host/share/path (no login) on a
     *  server NexPlayer already knows — the host adds the login itself;
     *  anything else is refused ("Can't read this file"). Runs off the
     *  main thread, gives up after 10 s; one read at a time per module —
     *  a newer call replaces an unfinished one, whose callback never
     *  comes. */
    void readMediaDetails(Context context, String uri, DetailsCallback callback);

    /** 5.2: details of the file playing in the player, from what the
     *  player already has (no new read). Needs "media-info"; null
     *  elsewhere. */
    MediaDetails playerMediaDetails(Activity player);

    /** 5.2: see {@link #playerNotifyAt}. Called on the main thread. */
    interface PositionAlarm { void onReached(Activity player, long posMs); }

    /** 5.2: call {@code alarm} once when playback reaches
     *  {@code posMs} going forward, within about 50 ms. Needs
     *  "player-events". One alarm per module: a new call replaces the
     *  old, a null alarm clears it. A seek past the point does not fire
     *  it; it stays set until playback reaches it, the file stops or a
     *  new file starts. To loop, seek inside the callback and set it
     *  again. False outside the player or without the permission. */
    boolean playerNotifyAt(Activity player, long posMs, PositionAlarm alarm);

    /** 5.2: pause / resume through the player's own play button path
     *  (icon, media session and resume point stay right). Need
     *  "player-controls"; false outside the player. Already paused /
     *  playing is a success that does nothing. */
    boolean playerPause(Activity player);
    boolean playerPlay(Activity player);
    /** 5.2: needs "player-controls"; false outside the player. */
    boolean playerIsPlaying(Activity player);
    /** 5.2: pause and show the next (+1) or previous (-1) frame: a
     *  precise seek of one frame duration from the video's frame rate
     *  (1/25 s if unknown), clamped to the file. Can take a moment on
     *  files with few keyframes. Needs "player-controls". Returns the
     *  new position, or -1 (outside the player, no permission, or a
     *  direction other than +1/-1). */
    long playerStepFrame(Activity player, int direction);

    /** 5.3: one UPnP media server found on the local network. {@code id}
     *  is stable across searches and address changes (the device UDN
     *  when the server gives one); {@code uri} lists its root folder
     *  with {@link #lanList}. */
    final class LanServer {
        public final String id, name, uri;
        public LanServer(String id, String name, String uri) {
            this.id = id; this.name = name; this.uri = uri;
        }
    }

    /** 5.3: results of {@link #lanStartDiscovery}, on the main thread.
     *  onServerFound may repeat for the same id. */
    interface LanDiscoveryListener {
        void onServerFound(LanServer server);
        void onServerLost(String id);
    }

    /** 5.3: a running discovery; stop() is safe to call more than once. */
    interface LanDiscovery { void stop(); }

    /** 5.3: one entry of a UPnP folder. {@code kind} is "folder",
     *  "video", "audio" or "other" (images and anything unplayable).
     *  {@code uri} lists a folder or plays an item. durationMs and
     *  sizeBytes are 0 when unknown (listings don't carry them). */
    final class LanEntry {
        public final String name, uri, kind;
        public final long durationMs, sizeBytes;
        public LanEntry(String name, String uri, String kind, long durationMs, long sizeBytes) {
            this.name = name; this.uri = uri; this.kind = kind;
            this.durationMs = durationMs; this.sizeBytes = sizeBytes;
        }
    }

    /** 5.3: result of {@link #lanList}, on the main thread. Exactly one
     *  of {@code entries} and {@code error} (plain words) is non-null. */
    interface LanListCallback { void onList(java.util.List<LanEntry> entries, String error); }

    /** 5.3: starts searching the local network for UPnP / DLNA media
     *  servers (libVLC, native: no Java HTTP). Needs "lan-media";
     *  without it the returned handle does nothing. Runs until stop()
     *  or the module is removed. Called on the main thread. */
    LanDiscovery lanStartDiscovery(Context context, LanDiscoveryListener listener);

    /** 5.3: lists a UPnP folder (a server's uri or a folder entry's
     *  uri) off the main thread, giving up after 15 s. Only local
     *  network addresses are listed. Needs "lan-media". */
    void lanList(Context context, String uri, LanListCallback callback);

    /** 5.3: asks the host to re-read this module's Network rows
     *  (NexModuleNetworkSource.networkRows) if the Network list is on
     *  screen; does nothing otherwise. */
    void refreshNetworkRows();
}
