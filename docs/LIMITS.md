# What the ModuleKit can and cannot build

The limits of a `.nx` module, stated plainly. A module is a
small signed package of managed code that runs inside the phone
app and talks to the player only through the versioned
`ModuleHost` contract (v1). Everything below follows from that:
if the contract does not offer it, the module does not do it.
Package format, manifest fields and lifecycle are in
[GUIDE.md](GUIDE.md); theme specifics are in
[THEMES.md](THEMES.md).

Modules are **phone-only**. The TV variant does not load `.nx`
packages, and there is no TV module surface to target.

## What a module can do

- **Its own screen.** One screen inside NexPlayer, built as a
  `View` by the entry class and hosted by the host's proxy
  activity, with resume/pause/back forwarding and a card
  (icon/banner, name, version, author, description) on the
  Modules page. Colours and layout inside the screen are the
  module's own; `palette()` reports the current host theme so
  the screen can follow it.
- **Host slots (contract v1).** The complete list:
  - bottom-navigation Modules section (`attachModulesNav`,
    `modulesEnabled`);
  - one file item-menu entry (`itemMenuLabel`/`onItemMenu`) —
    on 5.1 only the first installed module offering a label gets
    it, so a module must work without it; from 5.2 every module's
    row shows, and `NexModuleItemActions` adds rows with their own
    icons, on SMB items too;
  - playback of a module-served stream in the host player
    (`playForMe`, optionally with secure-window/no-history);
  - host pickers: media files, a local/internal folder, and a
    single user-loaded image (`pickMediaFiles`, `pickFolder`,
    `pickImage`), results via `onActivityResult`;
  - a biometric gate (`biometricAvailable`,
    `authenticateBiometric`);
  - one foreground-service proxy slot per module id
    (`startModuleService` and friends — see limits below);
  - fresh Wi-Fi LAN state (`networkState`: connected, private
    LAN or not, bindable Wi-Fi address/prefix, SSID, gateway);
  - app-wide theming from signed assets or user-loaded images
    (`moduleAsset`, `applyModuleTheme`, `applyUserTheme`,
    `clearModuleTheme`) — palette, wallpaper, blur/solid mode,
    header/refresh/navigation icon slots, contrast-guarded by
    the host.
- **Its own code and data.** Managed code compiled into a
  single `classes.dex`, using the Android SDK, the JDK, its own
  packages and the contract types. Signed asset files inside
  the `.nx` (`assets/<name>`). Persistent data in the app's
  private storage under a directory named for the module.
  Work such as sockets and threads is the module's own — a LAN
  server, for example, is module code kept alive by the
  foreground-service proxy, binding only the Wi-Fi address and
  serving only same-subnet private peers.

## What a module cannot do

- **No native code.** There is no `.so` support. The package
  entry list is exhaustive (`manifest.json`, `classes.dex`,
  `publickey.der`, `signature.bin`, optional
  `icon.png`/`banner.png`, optional `assets/<name>`); a `.so`
  or any other unexpected or duplicate entry refuses the whole
  package.
- **No Android components of its own.** A `.nx` carries no
  Android manifest, so a module cannot declare activities,
  services, broadcast receivers, content providers, intent
  filters or Android permissions — exported or otherwise. The
  only activity is the host's non-exported proxy screen; the
  only service is the host's non-exported foreground-service
  proxy. There is no boot receiver, alarm or scheduled-job
  slot in contract v1, and no way for another app to address a
  module directly.
- **No new Android permissions.** Manifest `permissions` are a
  disclosure list shown to the user before install (on the
  community warning screen for non-official modules). They are
  not Android runtime permissions, they grant nothing by
  themselves, and declaring one does not unlock a capability.
  What a module can actually reach is bounded by the host
  app's own Android permissions and by the contract slots.
  Declare exactly what the module uses: under-declaring is a
  publishing violation, over-declaring trains users to ignore
  the list.
- **No host internals.** The contract exposes no SMB
  credentials or saved logins, no vault keys or another
  module's data, no playback-engine access (no direct codec,
  decoder or player control — `playForMe` hands a stream to
  the host player), and no host classes beyond
  `neel.nex.player.modules.host`. Reaching for internals by
  reflection, importing other host packages, or bundling copies
  of the contract classes breaks the rules and, for bundled
  contract classes, the load itself. These are rules, not walls:
  module code runs in the host process (see
  [Trust, signing and isolation](#trust-signing-and-isolation)),
  so the host cannot technically stop a module that breaks them.
  The official review and the community warning screen exist
  for that reason.
- **No drawer/launcher bitmap.** Android launcher icons must be
  resources inside the APK, so neither a signed asset nor a
  user-loaded image can become the app-drawer icon — a platform
  limit, not a host choice. User and signed images apply
  in-app (wallpaper, header, refresh, navigation). The spec's
  `launcherAlias` field remains for contract compatibility and
  resolves to the default icon. The closest available route is
  a pinned home-screen shortcut wearing a user-chosen icon;
  the drawer icon stays the host's.
- **No restyling beyond the theme surface.** A theme sets the
  palette roles, wallpaper, blur/solid treatment and the named
  icon slots, with host contrast guards (text roles raised to
  readable contrast) applied before storing. It cannot change
  host layouts, screens, behaviour or the player's black
  background (accent tint only), and an unset slot keeps the
  host default.

## Trust, signing and isolation

- Every package is signed (`SHA256withRSA` over manifest, dex,
  artwork and assets) and verified on install and on every
  load; a bad signature, malformed entry or oversized package
  is refused and nothing is installed half-way. Signature v2
  (`signature-v2.bin`) also signs every entry's name and length;
  see the guide's [Signing](GUIDE.md#signing-key-backup-and-author-pinning)
  section for when to use it.
- The author key fingerprint (SHA-256 of `publickey.der`) is
  **pinned to the module id on first install**. Updates must
  use the same key or they are refused. Losing the private key
  means that id can never be updated again; a leaked key means
  anyone can sign updates for it. There is no recovery path.
- Modules signed with the official key (fingerprint pinned
  inside the host) install directly. Every other author is a
  **community module**: install first shows a warning screen
  with the author name, declared permissions and key
  fingerprint, and the user must confirm. Publishing the
  fingerprint with each release lets users check that screen
  against a source they trust.
- Storage is separated by directory per module, and module
  data is untouched by updates; what deletion does to that
  data is the module's declared behaviour (`removalPrompt` /
  `onRemove`), and a failed `onRemove` keeps the module
  installed. This separation is a contract boundary, not an
  operating-system sandbox: module code runs in the host app's
  process, so installing a community module is trusting its
  author. That is what the warning screen is for.

## Contract version and host updates

- The manifest `contract` field must equal the host contract
  version exactly (`1`). Any other value is refused at install
  and load, with a message naming both versions. There is no
  partial or degraded load for a mismatched contract.
- Within v1 the contract grows **additively only**: new slots
  may appear, existing ones keep their meaning, and older
  constructors keep working. Installed modules, their data and
  applied themes therefore survive host updates without a
  rebuild, as long as the host stays on contract v1.
- Updating a module means installing a newer package with the
  same id and the same signing key; if the old code was
  already loaded, the new code takes effect after an app
  restart. Data migrations are the module's job in `onLoad`
  and should tolerate skipped versions.

## Size limits

Enforced on install and on every load; exceeding any cap
refuses the package:

| Item | Cap |
|---|---|
| Whole `.nx` package (and each entry) | 64 MiB |
| `icon.png` | 512 KiB, 1024×1024 |
| `banner.png` | 2 MiB, 2048×1024 |
| Each `assets/<name>` | 4 MiB |
| All assets together | 8 MiB |
| User-loaded theme wallpaper | 8 MiB, 8192 px |
| User-loaded theme icon (each) | 2 MiB, 2048 px |
| User-loaded theme images (total) | 12 MiB |

Artwork is PNG-validated (magic bytes and dimensions) and
covered by the signature. Oversized user-loaded theme images
are downscaled by the host instead of refusing the theme;
invalid images refuse the whole theme rather than applying
half of it. Asset names are bare lowercase file names — no
directories.

## 5.2 timing limits

- `readMediaDetails` gives up after 10 s; one read per module at
  a time.
- `playerNotifyAt` fires within about 50 ms (the host checks every
  20 ms while an alarm is set and the file is playing).
- `playerStepFrame` uses the video's frame rate, or 1/25 s when it
  is unknown, and never steps into the last 250 ms of a file.

## Foreground-service limits

- One slot per module id. The host runs the service
  (`dataSync` type) with a notification carrying a Stop
  action, wake and Wi-Fi locks, an optional auto-off timer
  (`0` = never) and Wi-Fi change/loss watching. The module's
  own work stays in the module; the host only keeps the
  process alive.
- The host can stop the slot at any time — notification Stop
  (`user`), auto-off (`timer`), Wi-Fi change or loss
  (`network`), module deletion (`delete`), or the system
  (`system`) — reported through
  `ServiceEvents.onServiceStopRequested` on a background
  thread. The module must stop its own work there, promptly.
  Deleting a module force-stops its slot first.
- Android may refuse the start (for example from the
  background); `startModuleService` then returns `false` and
  the module must not claim to be running in the background.
  There is no guarantee against the system killing the process
  under pressure, and no way to restart automatically after a
  reboot or a kill — the user opens the module again.
