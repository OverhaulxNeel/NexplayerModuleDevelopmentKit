# NexPlayer module guide

Everything a module author needs: building a signed `.nx`
package step by step, the manifest contract, every host slot,
the permissions disclosure vocabulary, signing and author
pinning, publishing, and the install / update / delete
lifecycle — plus a troubleshooting table for the failures
authors actually hit.

A module is code loaded by the host through a separate class
loader whose parent is the app class loader. It runs in the
host's process with the host's permissions: the contract below
is the agreed boundary, not an operating-system sandbox, so
installing a module means trusting its author (see
[LIMITS.md](LIMITS.md#trust-signing-and-isolation)). The contract
types (`ModuleHost`, `NexModule`, package
`neel.nex.player.modules.host`) are shared between host and
module; module classes never enter the APK, and the module never
imports host internals. The contract is version 1 and evolves
additively only: new slots may appear, existing ones keep their
meaning, so a module built against v1 keeps working on newer
hosts that still speak contract v1.

Modules are phone-only; the TV variant does not load `.nx`
packages.

For the plain can/cannot summary — available slots, no native
code or exported components, no drawer bitmap, no host
internals or credentials, permissions as disclosure only,
contract and size limits, signing trust, host-update
compatibility, storage isolation and foreground-service
limits — see [LIMITS.md](LIMITS.md). Theme specifics are in
[THEMES.md](THEMES.md). This guide is the detailed contract
behind those summaries.

## Contents

- [The .nx package](#the-nx-package)
- [Build a module step by step](#build-a-module-step-by-step)
- [Manifest contract](#manifest-contract)
- [Entry point: NexModule](#entry-point-nexmodule)
- [Host slots: ModuleHost](#host-slots-modulehost)
- [NexPlayer 5.1 additions (minHost 77)](#nexplayer-51-additions-minhost-77)
- [Permissions: disclosure, not Android permissions](#permissions-disclosure-not-android-permissions)
- [The optional `slots` manifest field](#the-optional-slots-manifest-field)
- [Forbidden imports and rules](#forbidden-imports-and-rules)
- [Signing, key backup and author pinning](#signing-key-backup-and-author-pinning)
- [Publishing: repository, release and file naming](#publishing-repository-release-and-file-naming)
- [Install, update and delete lifecycle](#install-update-and-delete-lifecycle)
- [Troubleshooting](#troubleshooting)
- [Publishing checklist](#publishing-checklist)

## The .nx package

A `.nx` file is a zip with exactly these entries — anything
else, or a duplicate entry, is refused:

| Entry | Required | Notes |
|---|---|---|
| `manifest.json` | yes | See [manifest contract](#manifest-contract) |
| `classes.dex` | yes | Single dex with the module's classes |
| `publickey.der` | yes | Author RSA public key, X.509 DER |
| `signature.bin` | yes* | `SHA256withRSA` signature v1 (see [Signing](#signing-key-backup-and-author-pinning)) |
| `signature-v2.bin` | no* | Signature v2: names and lengths signed too. Needs a host with the v2 verifier (after 5.0.21); *a v2-only package may omit `signature.bin` |
| `icon.png` | no | PNG, ≤ 512 KiB, ≤ 1024×1024 |
| `banner.png` | no | PNG, ≤ 2 MiB, ≤ 2048×1024 |
| `assets/<name>` | no | Signed asset files (e.g. theme artwork) |

Limits, enforced on install and on every load:

- Whole package ≤ 64 MiB; every entry individually under the
  same cap. There is no native code: `.so` files are unexpected
  entries and refuse the package. Keep real modules far below
  the cap — it is a refusal ceiling, not a size target.
- `icon.png` / `banner.png` are PNG-validated (magic bytes and
  IHDR dimensions) against the caps above, and are covered by
  the signature, so the artwork shown on the Modules page is
  exactly what the author signed. A JPEG renamed to `.png`
  fails validation.
- Each `assets/<name>` ≤ 4 MiB, all assets together ≤ 8 MiB,
  and no asset may be empty. Asset names are bare file names
  matching `[a-z0-9][a-z0-9._-]{0,63}` — lowercase, no
  directories, no spaces.
- Verification failure of any kind (bad signature, wrong
  contract version, oversized or malformed entry) refuses the
  module. Nothing is installed half-way.

The Modules page card shows the banner/icon artwork, name,
version, author and description from the manifest. Tapping the
card opens the module screen; the only other control is Delete.

## Build a module step by step

### 1. Prerequisites

- **JDK 17 or newer** — `javac` on the `PATH` (the packer
  compiles your sources directly; there is no Android Gradle
  plugin step).
- **Android SDK** with at least one platform
  (`platforms/android-*/android.jar`, the compile classpath)
  and build-tools (`build-tools/*/d8`, which dexes your
  classes with `--min-api 23`). Point the packer at the SDK
  with `ANDROID_HOME` (or `ANDROID_SDK_ROOT`), a `sdk.dir=`
  line in the module's `local.properties`, or
  `--android-jar <path>` for the platform jar.
- **`openssl`** and **`zip`** — signing and packaging.
- **Python 3** — only for the `nxpack` verifier/key tool; it
  is standard-library only.
- **Gradle** — optional. The shell route needs no Gradle and
  no network. The Gradle route (`gradle packNx`) is a front
  door over the same `pack.sh`, so both produce the same
  package format and signing; see
  [`plugin/README.md`](../plugin/README.md).

Check the toolchain before debugging anything else:

```sh
javac -version                 # 17+
echo "$ANDROID_HOME"           # SDK root
ls "$ANDROID_HOME"/platforms/*/android.jar
ls "$ANDROID_HOME"/build-tools/*/d8
openssl version && zip -v | head -1 && python3 --version
```

### 2. Copy a template

Two starter modules ship in `templates/`:

- `templates/hello-module/` — the smallest real module: one
  palette-aware screen, no permissions. Start here for a
  general module.
- `templates/theme-module/` — a signed theme: palette,
  wallpaper, blur mode and icon slots via
  `ThemeSpec.Builder`. Start here for a theme; read
  [THEMES.md](THEMES.md) alongside it.

```sh
cp -r templates/hello-module my-module
cd my-module
rm -rf .dev-key build .gradle   # never inherit another build's
                                # dev key or output
```

The module directory layout the packer expects:

```text
my-module/
  manifest.json                 id, name, version, entry, …
  src/main/java/**/*.java       your NexModule implementation
  icon.png  banner.png          optional card artwork (root)
  assets/<name>                 optional signed asset files
  build.gradle  settings.gradle optional Gradle route
```

If you copy the template out of the kit tree, fix the relative
paths first: `settings.gradle` includes the plugin as a
composite build (`includeBuild '../../plugin'`), and the
`nexModule` block's defaults assume the kit layout. Point
`includeBuild`, `packScript` and `apiJar` at wherever the kit
actually lives, or just use the shell route with an explicit
path to `plugin/pack.sh`.

### 3. Edit the manifest

`manifest.json` is the module's identity card. Change every
field from the template — above all `id` and `entry`:

```json
{
  "id": "com.example.hello",
  "name": "Hello Module",
  "version": "1.0.0",
  "versionCode": 1,
  "contract": 1,
  "entry": "com.example.hello.HelloModule",
  "author": "Example Author",
  "description": "One or two plain sentences about what it does.",
  "accent": "#3E7CB1",
  "permissions": ["private-storage"]
}
```

Field rules are in the [manifest contract](#manifest-contract)
below. Two decisions are effectively permanent, so make them
before the first release anyone installs:

- **`id`** — the author key is pinned to it on first install.
  A new id is a new module: no update path, no data carry-over
  guarantee.
- **Signing key** — see step 7. The first published build's
  key is the only key that can ever update that id.

Keep `contract` at `1`. It is not your module's version; it is
the host contract version, and any other value is refused.

### 4. Write the entry class

Rename the template package and class to match `entry`
(`src/main/java/com/example/hello/HelloModule.java` for the
manifest above). The entry class must be public, implement
`neel.nex.player.modules.host.NexModule`, and have a public
no-argument constructor — the host instantiates it reflectively
and refuses anything else.

Implement **every** `NexModule` method, even as a no-op: the
host calls them all (resume/pause, Back, activity results,
removal, lock). The template shows the minimal honest shape;
the [entry-point table](#entry-point-nexmodule) says what each
method must do.

Practical rules for module code:

- **Programmatic UI only.** A `.nx` carries no Android
  resources — no layouts, no `R`, no drawables from XML. Build
  views in code, as the templates do, and decode any images
  from signed assets (`host.moduleAsset(name)`) or user-picked
  files.
- **Compile against the contract, never bundle it.**
  `ModuleHost`/`NexModule` come from the host class loader at
  runtime. The packer already dexes only your classes; if you
  dex by hand, keep contract classes out of `classes.dex` or
  type identity breaks and the load fails.
- **Resolve the palette fresh.** Call `host.palette(activity)`
  in `createScreen` (and again when the screen resumes if it
  stays open across theme changes) so the screen follows the
  current host theme. Never hard-code one host theme and claim
  to match — or deliberately use your own colours inside your
  screen and say so.
- **Keep the `ModuleHost`, not the `Activity`.** Store the
  host reference from `onLoad`; it is bound to your module id.
  Use the `Activity` passed to each callback for that call
  only, so a destroyed screen is not leaked.
- **Mind the threads.** `createScreen`, resume/pause, Back and
  the biometric callback run on the main thread;
  `onRemove` and the foreground-service stop callback run on
  background threads. Do file/network work off the main
  thread, and never block a stop callback for long.
- **Declare what you use.** Every capability you touch needs
  its string in `permissions` (step 3) — see
  [Permissions](#permissions-disclosure-not-android-permissions).

### 5. Add artwork and assets

- `icon.png` and `banner.png` sit in the module root (the
  packer also accepts them under `assets/` and promotes them
  to the package root — pick one location, root preferred, so
  the same file is not also shipped as an asset). The
  templates use 512×512 and 1024×512, comfortably inside the
  caps. Artwork is optional, but a module without it shows a
  plain card; artwork is signed, so what users see is what
  you shipped.
- `assets/<name>` files are signed payload your code reads
  back with `host.moduleAsset("<name>")` — theme wallpaper and
  icons, data tables, text. Names are bare lowercase file
  names (`wallpaper.png`, `nav-home.png`); each file ≤ 4 MiB,
  all together ≤ 8 MiB. Anything in `assets/` is inside the
  signed package: never put secrets, credentials or private
  endpoints there — anyone can unzip a `.nx`.
- Recompress artwork before packing. The caps are refusal
  limits; a card icon does not need to approach 512 KiB.

### 6. Validate the source tree

Before packing, run the kit verifier over the module
directory. It checks the manifest strictly (field shapes,
permission/slot vocabulary, contract version) and scans your
sources for forbidden host-internal references:

```sh
./nxpack validate my-module
```

Fix everything it reports. A clean source validation does not
guarantee the host accepts the package — the host re-verifies
the signed bytes — but it catches the common author errors
(typos in permission strings, a wrong `contract`, an import of
a host internal) on the build machine instead of on a phone.

### 7. Choose a signing key: dev vs release

With no key given, the packer generates a **dev key** once in
`<module-dir>/.dev-key/` and reuses it for later packs. That
is fine for local testing — and only for local testing:

- `.dev-key/` is git-ignored; never commit it, never ship it,
  and never publish a dev-signed build as a release. If the
  folder is deleted, the next pack silently generates a
  *different* key, and that build can no longer update an
  install pinned to the old one.
- For anything anyone else installs, generate a release key
  once, back it up, and pass it explicitly on every pack
  (`--key`, or `signingKey` in `build.gradle`). Key generation
  and backup are covered under
  [Signing](#signing-key-backup-and-author-pinning).

Decide this before the first shared build, not after: the key
that signs the first install of an id is pinned to that id.

### 8. Pack and sign

Shell route (no Gradle, no network):

```sh
plugin/pack.sh my-module --out build/my-module-1.0.0.nx
# release build:
plugin/pack.sh my-module --key /path/to/author-private.pem \
    --out build/my-module-1.0.0.nx
```

`pack.sh <module-dir>` options: `--out file.nx` (default
`build/<last-id-segment>-<version>.nx` inside the module dir),
`--key private.pem`, `--pub public.der` (default: derived from
the key), `--api nexmodule-api.jar` (default: a built kit jar
if present, else the kit's contract sources read-only — a
fresh clone packs with no pre-build; `$NEXMODULE_API_JAR` also
works), and `--android-jar path`.

Gradle route, same output:

```sh
cd my-module && gradle packNx
```

with the template's `build.gradle`:

```gradle
plugins { id 'neel.nex.module' }
nexModule {
    outputFile = layout.buildDirectory.file('my-module-1.0.0.nx')
    signingKey = file('keys/release-private.pem')  // unset = dev key
    // apiJar     = file('../../nexmodule-api/build/libs/nexmodule-api.jar')
    // moduleDir  = layout.projectDirectory          // default
    // packScript = file('../../plugin/pack.sh')     // default, kit layout
}
```

Either way the packer compiles against the contract only,
dexes only your classes, and signs
`manifest.json + classes.dex + icon.png? + banner.png? +
assets/…` (sorted by bare name) with `SHA256withRSA`.

Name the output `<name>-<version>.nx` (for example
`hello-1.0.0.nx`) and keep that name through publishing — see
[Publishing](#publishing-repository-release-and-file-naming).

### 9. Verify the packed file

```sh
./nxpack validate build/my-module-1.0.0.nx   # signature, limits, dex scan
./nxpack inspect  build/my-module-1.0.0.nx   # manifest, fingerprint, entries
unzip -l build/my-module-1.0.0.nx            # entry list, by eye
sha256sum build/my-module-1.0.0.nx           # for the release notes
```

`validate` exits `0` on success, `1` on a validation or
verification failure, `2` on a usage error. `inspect` prints
the manifest fields, the full author fingerprint and every
entry with its size, then verifies — it prints what is there
even when verification then fails, so a tampered file can
still be identified. Check the fingerprint against the one
you publish, and the entry list against the package table
above: no extra files, no contract classes, no key material.

`nxpack` can also sign a pre-built package directory
(`manifest.json` + `classes.dex` [+ artwork/assets]) without
`pack.sh`: `./nxpack sign <package-dir> --key author-private.pem
[--out m.nx]`. It validates before signing and re-verifies
the exact bytes it writes.

### 10. Install on a device

Two routes, verified identically (signature, contract version,
size limits, author pinning):

1. **From inside NexPlayer** — open the Modules section, tap
   **+**, and pick the `.nx` file.
2. **Open-with / share** — open the `.nx` file from a file
   manager and choose NexPlayer, or share it to NexPlayer.
   If the Modules section is turned off in Settings, nothing
   is installed and the app says so; the section can only be
   turned off while zero modules are installed. If NexPlayer
   is not offered at all, see
   [Troubleshooting](#troubleshooting) — some file managers
   hand over a document with no `.nx` filename, which no
   intent filter can recognise; the **+** picker always works.

Before installing, the host shows a confirmation: name,
version, author, declared permissions, and the author key
fingerprint prefix. A module signed with the official key is
labelled as verified; every other author is a **community
module** and the screen says so plainly — it runs code inside
NexPlayer, and confirming is the trust decision. On confirm,
the file is copied into the app's private storage read-only
and loaded live. Replacing an already-loaded module with a
newer build takes effect after an app restart (see
[Update](#install-update-and-delete-lifecycle)).

### 11. Test checklist

Exercise the exact `.nx` you intend to ship, on a real phone,
from a clean state:

- [ ] `nxpack validate` and `nxpack inspect` pass on the
      final file; fingerprint matches the published one.
- [ ] Fresh install via the **+** picker: confirmation shows
      the right name, author, permissions and fingerprint
      prefix; cancelling installs nothing.
- [ ] Fresh install via open-with from a file manager (and
      via share, if you will tell users to use it).
- [ ] Card shows the intended icon/banner, name, version,
      author, description and accent.
- [ ] First open, resume/pause, Back behaviour (including any
      in-module navigation Back should consume first).
- [ ] Screen follows each host theme (light, dark, and a
      module-applied theme if relevant) — or deliberately
      keeps its own colours, readably, in all of them.
- [ ] Every declared permission's feature works; every feature
      used is declared. Pickers cancelled as well as completed;
      biometric unavailable as well as available.
- [ ] Item-menu entry present/absent as designed, including
      when another module already holds the slot.
- [ ] Foreground service: start, notification Stop, auto-off,
      Wi-Fi loss/change, and a refused start (background)
      handled without claiming to run.
- [ ] Theme apply/clear (theme modules): contrast readable,
      missing/oversized user image handled, clear restores the
      previous theme.
- [ ] Update over the previous release with real data present:
      same id, same key, restart, data intact and migrated.
- [ ] Update signed with a different key is refused (test
      with a throwaway key on a test install, not on users).
- [ ] Delete with data present: prompt says what happens,
      `onRemove` result honoured, theme/service cleaned up.
- [ ] Reinstall after delete behaves as documented (kept data
      picked up, or a genuinely fresh start).
- [ ] Host app updated over the installed module: module,
      data and applied theme survive.


## Manifest contract

`manifest.json` is a flat JSON object (≤ 64 KiB):

```json
{
  "id": "com.example.hello",
  "name": "Hello Module",
  "version": "1.0.0",
  "versionCode": 1,
  "contract": 1,
  "entry": "com.example.hello.HelloModule",
  "author": "Example Author",
  "description": "One or two plain sentences about what it does.",
  "accent": "#3E7CB1",
  "permissions": ["private-storage"]
}
```

| Field | Rules |
|---|---|
| `id` | `[a-z0-9][a-z0-9._-]{1,63}` (2–64 chars). Reverse-domain style, unique, and permanent: the author key is pinned to this id (see [Author pinning](#signing-key-backup-and-author-pinning)). Pick it once, carefully. |
| `name` | Non-empty, ≤ 80 chars. Shown on the module card and the install confirmation. |
| `version` | Human version string, e.g. `1.2.0` (digits and dots, optional `-`/`+` suffix, ≤ 32 chars). Shown on the card; used in the release file name. |
| `versionCode` | Integer ≥ 1. Increase on every release, even when `version` only gains a suffix. |
| `contract` | Must equal the host contract version (`1`). A mismatch is refused with a message naming both versions. |
| `entry` | Fully qualified class name of your `NexModule` implementation, in your own package. Must be a dotted name; the class needs a public no-argument constructor. |
| `author` | Non-empty, ≤ 80 chars. Shown on the card and the install confirmation. Use the name users can check your releases against. |
| `description` | Plain summary, ≤ 500 chars, shown on the card and confirmation. Keep it honest and specific — it is part of the trust decision. |
| `accent` | Optional `#RRGGBB` tint for the card. Omit or leave empty for the host default. |
| `permissions` | Array of strings from the [vocabulary below](#permissions-disclosure-not-android-permissions), no duplicates. Declare everything the module uses, nothing it does not. |
| `slots` | Optional; see [the `slots` field](#the-optional-slots-manifest-field). Host v1 ignores it. |
| `minHost` | Optional integer: the oldest NexPlayer `versionCode` the module needs. An older host refuses the install with "needs a newer NexPlayer". Required (`77` or more) when the module uses anything in [NexPlayer 5.1 additions](#nexplayer-51-additions-minhost-77); `nxpack` checks the dex for that. |
| `features` | Optional (5.1, needs `minHost` 77): up to 16 `{"id", "name", "default"}` objects. The host shows one switch per feature and stores the choice; see [Feature switches](#feature-switches). Ids `[a-z0-9_-]`, 1–32 chars, unique; names ≤ 64 chars; `default` true or false (true when omitted). |

Unknown fields are ignored by the current host reader and
flagged as warnings by `nxpack validate`; do not rely on them.
The length and shape limits above are enforced by `nxpack`;
the host enforces the essentials (id shape, non-empty
name/version/author, contract match) and refuses the package
when they fail. Satisfy the stricter reader and both pass.

## Entry point: NexModule

The host instantiates the manifest `entry` class and drives it
through `NexModule`. Every method must be implemented; a
no-op is fine where the module genuinely has nothing to do.

| Method | When / meaning |
|---|---|
| `onLoad(host)` | Once, after verified load. Keep the `ModuleHost` reference; it is bound to this module's id. Run data migrations here (see [Update](#install-update-and-delete-lifecycle)). |
| `createScreen(activity)` | Build and return the module's screen `View`. The host proxy activity hosts it and manages the bottom navigation around it (the bar hides inside a module page and returns on the way out). Resolve `host.palette(activity)` fresh here. |
| `onScreenResume()` / `onScreenPause()` | Screen lifecycle forwarding. Refresh state that may have changed while paused; stop screen-only work on pause. |
| `onBackPressed()` | Return `true` if the module consumed Back (e.g. navigated up a folder); `false` lets the host leave the screen. |
| `onActivityResult(requestCode, resultCode, data)` | Results of host pickers launched through `ModuleHost`. Match on the request code you passed; handle cancellation (`resultCode` not OK, `data` null) without crashing or half-applying state. |
| `itemMenuLabel()` | Label for the file item-menu slot, or `null` for no menu entry. On NexPlayer 5.1 only the first installed module offering a label gets the slot; from 5.2 every module's row shows. Local items only, lock icon. For your own icon, SMB items or several rows, use `NexModuleItemActions` (5.2). |
| `onItemMenu(activity, root, isDirectory, displayName, onDone)` | The user chose your item-menu entry for a file/folder. `root` is the file or folder, `displayName` its shown name. Call `onDone` when finished so the host can refresh — including on failure paths. |
| `removalPrompt(activity)` | Delete confirmation text, or `null` for the generic prompt. A module holding user data must explain what happens to it (deleted, restored, or kept for reinstall). |
| `onRemove(activity, progress, errorOut)` | Delete hook, run on a background thread before the `.nx` is removed. Report progress through `progress`, put a human reason in `errorOut[0]` on failure, and return `{ok, failed}` counts; any failure keeps the module installed and its data untouched. See [Delete](#install-update-and-delete-lifecycle). |
| `lock()` | Lock any live session (host backgrounding, removal). Drop decrypted material and authenticated state here; the next use must re-authenticate. |

## Host slots: ModuleHost

`ModuleHost` is the only way a module talks to the player.
There is no other host surface: no playback-engine access, no
saved logins or credentials, no other module's data. The
complete contract v1 surface, grouped by purpose:

### Screen and navigation

- `palette(activity)` — the current host theme palette
  (`background`, `surface`, `text`, `secondary`, `accent`,
  `focus`, `border`, `accentSoft`, `onAccent` as ARGB ints),
  resolved fresh on every call. Use it so the module screen
  follows the active host theme, including a module-applied
  theme; or deliberately use your own colours inside your
  screen. Never hard-code one host theme and claim to match.
- `attachModulesNav(activity)` — attach the host bottom bar
  with the Modules section active. The proxy activity normally
  does this for the module screen; call it only if your flow
  replaces the content view and needs the bar back.
- `modulesEnabled(activity)` — is the Modules section enabled
  in host settings? (It can only be turned off while zero
  modules are installed, so an installed module normally sees
  `true`; the check exists for completeness.)

### Playback

- `playForMe(activity, url, title, vault)` — play a
  module-served stream in the host player. The module serves;
  the host plays. `vault=true` adds secure-window
  (`FLAG_SECURE`) and no-history behaviour for sensitive
  content. There is no direct access to the playback engine,
  codecs or player controls, and no way to observe playback
  beyond handing over the stream. Declare `play-for-me`.

### Pickers

Results arrive via `onActivityResult` under the request code
you pass. The user picking a file is the consent for that
file; a picker grants no standing access to storage.

- `pickMediaFiles(activity, requestCode)` — host document
  picker for video/audio files. Declare `file-picker`.
- `pickFolder(activity, requestCode)` — folder picker
  restricted to local/internal storage (no network or USB
  tabs). The result intent carries `EXTRA_PICKED_FOLDER`
  (absolute local path) and `EXTRA_PICKED_FOLDER_TITLE`
  (friendly title). Declare `folder-picker`.
- `pickImage(activity, requestCode)` — document picker for
  one image, for artwork the user loads themselves (theme
  builders). Declare `image-picker`.

### Biometric gate

- `biometricAvailable(activity)` — can a biometric prompt be
  shown now?
- `biometricUnavailableNote(activity)` — human explanation
  when it cannot (`""` when available). Show it; do not guess
  at the reason.
- `authenticateBiometric(activity, title, subtitle, callback)`
  — show the prompt; `callback.onSuccess()` / `onError()` on
  the main thread. Always handle the unavailable case with a
  clear message; never fall back to an unauthenticated path
  silently, and never imitate the system prompt with your own
  UI. Declare `biometric`.

### Foreground-service proxy

One slot per module id. The host runs a foreground service
(`dataSync` type) with a notification carrying a Stop action,
wake and Wi-Fi locks, an optional auto-off timer and Wi-Fi
change/loss watching. The module's own work — sockets,
threads — stays in the module; the host only keeps the
process alive. There is no boot receiver, alarm or
scheduled-job slot, and no restart after a reboot or a system
kill: the user opens the module again.

- `startModuleService(context, title, text, autoOffMinutes,
  events)` — start (or replace) the slot. `autoOffMinutes`
  `0` means never auto-off. Stop requests arrive through
  `events.onServiceStopRequested(reason)` on a background
  thread, where reason is `user` (notification Stop), `timer`
  (auto-off), `network` (Wi-Fi changed/lost), `delete`
  (module removed) or `system`. Stop your work inside that
  callback, promptly. Returns `false` when Android refuses
  the start (for example from the background) — the module
  must then not claim to be running in the background, and
  should tell the user to start it from the module screen.
  Declare `foreground-service`.
- `updateModuleService(context, title, text)` — update the
  notification text; returns whether the slot was running.
- `stopModuleService(context)` — stop the slot. Does not fire
  the callback; the caller owns stopping its own work.
- `isModuleServiceRunning(context)` — is the slot currently
  running? Check before claiming state in your UI.

### Network state

- `networkState(context)` — fresh Wi-Fi LAN state, resolved
  on every call: `wifiConnected`, `lan` (true only on a
  private IPv4 Wi-Fi network), `wifiIp` and `prefixLength`
  (the address a LAN server may bind), `ssid` (may be `""`
  when Android hides it), `gateway`, and `note` (a human
  explanation when the network is not usable, `""` when it
  is). Declare `network-state`; a module that also listens
  declares `lan-server` as well. LAN servers must bind only
  the Wi-Fi address and serve only same-subnet private peers.

### Theming

- `moduleAsset(name)` — bytes of a signed `assets/<name>`
  entry from your own `.nx`, or `null` when absent. This is
  also the general way to read signed payload files.
- `applyModuleTheme(activity, spec)` — apply an app-wide
  theme built from signed assets named in the spec. Returns
  `false` when the spec or a named asset is invalid; a
  named-but-missing asset refuses the whole theme rather than
  applying half of it.
- `applyUserTheme(activity, spec, assets)` /
  `applyUserThemeDetailed(activity, spec, assets)` — apply a
  theme whose artwork the user loaded at runtime, handed over
  as bytes keyed by the `SLOT_*` constants (`SLOT_WALLPAPER`,
  `SLOT_ACCENT`, `SLOT_HEADER`, `SLOT_REFRESH`,
  `SLOT_NAV_HOME`, `SLOT_NAV_VIDEOS`, `SLOT_NAV_NETWORK`,
  `SLOT_NAV_MODULES`, `SLOT_NAV_SETTINGS`, `SLOT_DRAWER`).
  Spec asset-name fields then only mark slot presence. The
  detailed variant returns `null` on success or a specific
  human error naming the failing image or colour; oversized
  user images are downscaled by the host instead of refused.
  Prefer the detailed variant so failures are explainable.
- `clearModuleTheme(activity)` — remove this module's theme
  and restore the previous host theme; a no-op when another
  theme is active.
- `activeModuleThemeId(activity)` — theme id currently
  applied by a module, or `""`.

Declare `theme` for any of the apply calls. The spec itself —
palette roles, blur/solid modes, blur styles, icon slots,
contrast guards and the launcher-icon limit — is documented
in [THEMES.md](THEMES.md).

### Nested contract types

`ModuleHost.Palette`, `ModuleHost.ThemeSpec` (with its
`Builder`), `ModuleHost.NetworkState`, and the callback
interfaces `Progress`, `BiometricCallback` and `ServiceEvents`
are part of the contract and may be referenced freely.
`ModuleHost.CONTRACT_VERSION` is `1`. Nothing else under
`neel.nex.player.*` is contract.

## NexPlayer 5.1 additions (minHost 77)

NexPlayer 5.1.0 (`versionCode` 77) added to contract v1 without
changing its number; the host refuses any contract number but its
own, so a bump would lock out every installed module. Instead, a
module that uses anything below declares `"minHost": 77`: older
hosts then refuse it with a clear message rather than crashing at
the first call. `nxpack validate` fails a package whose dex uses
these types or calls without it.

### Feature switches

Declare `features` in the manifest. The host shows a **Features**
pill on the module's card (labelled **Settings** if the module
also has a settings page) that opens one switch per feature, and
stores the state itself; it is wiped when the module is deleted.

| Call | Purpose |
|---|---|
| `featureEnabled(Context, featureId)` | Whether the user has it on. An id the manifest doesn't declare is always off. |
| `registerFeatureEvents(FeatureEvents)` | Hear `onFeatureToggled(id, on)` on the main thread; `null` unregisters. |

Every host slot below names a feature, and the host only calls
it while that feature is on, so a module can't bypass the switch.

### Player controls: `NexModulePlayerControls` (permission `player-controls`)

Optional interface on the entry class (extends `NexModule`). The
host ignores it unless the manifest declares `player-controls`.

| Method | Purpose |
|---|---|
| `playerDragFeature(side)` | Feature id gating one-finger vertical swipes on `SIDE_LEFT` / `SIDE_RIGHT` of the video, or `null`. |
| `onPlayerDrag(player, side, phase, fraction)` | `PHASE_START` / `PHASE_MOVE` / `PHASE_END`; `fraction` = upward travel since touch-down in video heights (−1..1). Swipes start more than 48 dp from the screen edges, must be more vertical than horizontal, and never fire while the player is locked or pinching. |
| `playerToolButtons()` | Up to 3 `ToolButton(id, label, iconAsset, featureId[, replaces])`. With `replaces` set to `TOOL_LOCK`, `TOOL_ASPECT`, `TOOL_SPEED`, `TOOL_SLEEP` or `TOOL_ROTATE`, the button takes that player button's exact place and hides it while the feature is on; with `iconAsset` null it wears the player's own icon. The first module to claim a player button gets it; a button naming an unknown or taken one is not shown. Other buttons go after the player's own and need an icon: a signed `assets/` PNG, white glyph, tinted by the host. |
| `onToolButton(player, id)` | A button was tapped. |

Host calls for the player (`false`/`-1` anywhere but the player):
`playerSetBrightness(player, 0..1 or <0 = system)` changes only
the player window, never the system setting; `playerBrightness`;
`playerShowChip(player, text)`; `playerShowLevel(player, LEVEL_BRIGHTNESS or
LEVEL_VOLUME, 0..1)` shows a small bar that fills from the bottom,
with the icon and percentage (brightness on the left edge, volume on
the right) and hides itself shortly after the last call;
`playerSetInputLocked` /
`playerInputLocked`. Volume needs no host call:
`AudioManager.STREAM_MUSIC` from the module.

### Player events (permission `player-events`)

`registerPlayerEvents(PlayerEvents)` returns false unless the
manifest declares `player-events`. `onStart(uri, title, durationMs)`,
`onPosition(posMs)` (at most once a second), `onStop(posMs,
completed)`. URIs never carry a login, query or fragment: an SMB
file arrives as `smb://host/share/path`. Also `playerSeek(player,
ms)`, `playerPosition(player)` and `playerAddSubtitle(player,
file, select)` for a `.srt/.ass/.ssa/.vtt/.sub` file of at most
5 MiB that the module wrote to its private storage (a file outside
`Context.getFilesDir()` is refused).

If the object you register also implements
`ModuleHost.PlayerScreenEvents`, the host calls
`onPlayerScreenStart(player, uri, title)` right after `onStart`,
with the player activity, so the module can call the player
methods above as a file starts (for example to re-attach a
subtitle it saved for that file).

### Subtitle panel rows: `NexModuleTrackActions`

Needs the `player-controls` permission. `subtitleActions()` returns
rows (`TrackAction(id, label, featureId)`) shown under the subtitle
tracks of the player's Audio & Subtitles panel, each only while its
feature is on. Ids match `[a-z0-9_-]{1,32}`; labels show up to 40
characters. A tap closes the panel, then calls
`onTrackAction(player, id)` on the main thread. Phones only.

### Folder listings: `NexModuleBrowser` (permission `listing`)

The host ignores the interface unless the manifest declares
`listing`. `browserFeature()` gates it; `hideFromListing(uris)` and
`listingBadges(uris)` run once per folder listing on a background
thread with login-free URIs. A module can only hide or label
listed entries, never add one; badges show up to 12 characters,
and the host's own Up next / Resume / Watched badges win. Keep it
fast: the listing waits.

### Settings page: `NexModuleSettings`

`createSettings(activity)` returns a view shown under the
module's feature switches, from its card on the Modules page.


## NexPlayer 5.2 additions (minHost 78)

NexPlayer 5.2.0 (`versionCode` 78) adds more to contract v1, the same
way as 5.1: a module that uses anything below declares
`"minHost": 78`, and `nxpack validate` fails a package whose dex uses
these types or calls without it.

### File menu rows: `NexModuleItemActions` (permission `item-actions`)

The host ignores the interface unless the manifest declares
`item-actions`. `itemActions()` returns rows
(`ItemAction(id, label, iconAsset, featureId, files, folders)`) for
the ⋮ menu of files and folders — local, USB and SMB — each only while
its feature is on. Ids match `[a-z0-9_-]{1,32}`. `iconAsset` is a
signed `assets/` PNG (white glyph; the host tints it), or `null` for
the generic module icon. Rows go after the host's own, before
Details. A tap calls `onItemAction(activity, id, uri, isDirectory,
displayName, onDone)` on the main thread; `uri` is a local absolute
path or `smb://host/share/path` with no login, query or fragment.

### File details: `readMediaDetails` (permission `media-info`)

`readMediaDetails(context, uri, callback)` reads a file without
playing it: a local absolute path, or a login-free `smb://` URI on a
server NexPlayer already knows (the host adds the login; your module
never sees it). `content://`, http and anything else is refused with
"Can't read this file". The read runs off the main thread and gives
up after 10 s ("Took too long to read this file"); the callback comes
on the main thread with exactly one of `MediaDetails` or an error.
One read at a time per module: a newer call replaces an unfinished
one, whose callback never comes. `playerMediaDetails(player)` returns
the playing file's details without a new read.

`MediaDetails`: `container` (file extension, upper-case, or ""),
`durationMs`, `sizeBytes`, `bitrate` (bits/s; 0 = unknown) and
`tracks`. Each `Track` has `kind` (`video`, `audio`, `subtitle`),
`codec`, `language`, `description`, `profile`, `level`, `bitrate`;
video adds `width`, `height`, `frameRateNum/Den`, `sarNum/Den`,
`orientation`; audio adds `channels`, `sampleRate`. There is no HDR
field: libVLC 3 doesn't report it.

### Details part and Video information: `NexModuleMediaInfo` (permission `media-info`)

An optional interface for the module object. The first installed
module that implements it, declares `media-info` and has the place's
feature on serves that place:

- `detailsFeature()` / `createDetailsView(activity, uri, displayName)`:
  your view goes under the rows of the file Details screen, for video
  and audio files (local, USB and SMB; `uri` has no login, query or
  fragment). Return `null` to add nothing; read slowly off the main
  thread and fill the view later.
- `videoInfoFeature()` / `onVideoInfo(player)`: the player's
  ⋯ → Video information was tapped. Return `true` when you showed
  something; `false` shows the host's own dialog.

Without such a module, or when your code throws, both places are the
host's own.

### Network rows and LAN media: `NexModuleNetworkSource` (permission `lan-media`, 5.3)

Needs `"minHost": 79`. A module that implements it, declares
`lan-media` and has its feature on adds rows to the Network list,
after the saved SMB servers:

- `networkFeature()`: the feature that switches your rows.
- `onNetworkVisible(context, visible)`: the Network list came on
  screen or left it. Start and stop searching here, nowhere else.
- `networkRows(context)`: your rows now (`NetworkRow(id, title,
  subtitle, folderUri)`). Called on the main thread when the list
  loads: no I/O. Call `host.refreshNetworkRows()` when they change.
- `listFolder(context, folderUri, callback)`: the user opened a row
  or one of your folders. Answer with `LanEntry` items (kind
  `folder`, `video`, `audio`), or an error text. The host shows them
  in its own browser, read-only: no copy, move, delete or rename;
  files play by their URI.
- `onForgetRow(context, rowId)`: the user long-pressed a row and
  chose Forget.

The host does the networking, with libVLC, so your module needs no
HTTP code:

- `host.lanStartDiscovery(context, listener)` finds UPnP / DLNA
  media servers (`LanServer(id, name, uri)`, the id is the server's
  UDN). Servers already found are replayed to a new listener. Call
  `stop()` on the handle when Network leaves the screen.
- `host.lanList(context, uri, callback)` lists one UPnP folder
  (15 s timeout, callback on the main thread). Only `upnp://` or
  `http://` links to a private or link-local IP address are allowed.

Without `lan-media` discovery does nothing and `lanList` answers
"Not allowed".

### Position alarm: `playerNotifyAt` (permission `player-events`)

`playerNotifyAt(player, posMs, alarm)` calls `alarm.onReached(player,
posMs)` once, within about 50 ms, when playback reaches `posMs` going
forward. A seek past the point doesn't fire it; it stays set until
playback reaches it, the file ends or another file starts. One alarm
per module (a new call replaces it, `null` clears it). For an A-B
loop, seek to A inside the callback and set the alarm again.

### Playback calls (permission `player-controls`)

`playerPause(player)`, `playerPlay(player)` (through the player's own
play button, so its icon and resume point stay right),
`playerIsPlaying(player)`, and `playerStepFrame(player, +1 | -1)`:
pause, then show the next or previous frame (one frame duration from
the video's frame rate, 1/25 s if unknown; it can take a moment on
files with few keyframes). Returns the new position, or -1.


## Permissions: disclosure, not Android permissions

Manifest `permissions` are a **disclosure list**: the strings
are shown to the user on the install confirmation — name,
author, permissions, fingerprint prefix — before anything is
installed, and the user confirms or cancels there. That
confirmation is the approval. There is no second prompt, no
per-permission toggle, and no way to ask again later; a module
that needs a capability it did not declare must ship an update
that declares it, and the update's confirmation is where the
user sees the change.

They are **not Android permissions**:

- A `.nx` carries no Android manifest, so a module cannot
  declare Android permissions, activities, services,
  receivers, providers or intent filters — exported or
  otherwise. The only activity is the host's non-exported
  proxy screen; the only service is the host's non-exported
  foreground-service proxy.
- Declaring a string grants and unlocks nothing by itself.
  Capability comes from the host slots above, and what a
  module can actually reach is bounded by the host app's own
  Android permissions. If the host does not hold an Android
  permission, no manifest string gives it to a module.
- Conversely, the list is a publishing contract, not a
  sandbox switch: using a capability without declaring it is
  a violation even if the code runs. A module found doing so
  should be treated as untrusted, however benign the use.
  Over-declaring is also wrong — it trains users to ignore
  the list, and it makes your confirmation screen scarier
  than your module deserves.

Declare exactly what the module uses, using only this
vocabulary (unknown strings fail `nxpack validate`):

| Permission | Declare when the module… | Host surface |
|---|---|---|
| `private-storage` | stores its own persistent data in the app's private storage | module data directory |
| `file-picker` | lets the user pick media files | `pickMediaFiles` |
| `folder-picker` | lets the user pick a local folder | `pickFolder` |
| `image-picker` | lets the user pick an image (e.g. theme artwork) | `pickImage` |
| `play-for-me` | plays module-served streams in the host player | `playForMe` |
| `item-menu` | offers a file item-menu entry | `itemMenuLabel` / `onItemMenu` |
| `biometric` | gates anything behind biometric authentication | `authenticateBiometric` |
| `foreground-service` | keeps work alive in the background | `startModuleService` |
| `network-state` | reads Wi-Fi LAN state | `networkState` |
| `lan-server` | listens for connections on the local network | module sockets + service proxy |
| `theme` | applies an app-wide theme | `applyModuleTheme` / `applyUserTheme*` |
| `player-controls` | adds swipes, tool buttons, brightness or lock to the video player (5.1; required: the host ignores the interface without it) | `NexModulePlayerControls` |
| `player-events` | is told what plays and where (5.1; required: the host refuses the listener without it) | `registerPlayerEvents` |
| `listing` | sees and hides or labels entries in folder listings (5.1; required: the host ignores the interface without it) | `NexModuleBrowser` |
| `item-actions` | adds rows to the file and folder ⋮ menu and sees the path of items it is used on (5.2; required: the host ignores the interface without it) | `NexModuleItemActions` |
| `media-info` | reads the tracks and details of files, and may add a part to Details and take over the player's Video information (5.2; required) | `readMediaDetails` / `playerMediaDetails` / `NexModuleMediaInfo` |
| `lan-media` | finds media servers on the Wi-Fi and lists their folders, and may add rows to the Network list (5.3; required) | `lanStartDiscovery` / `lanList` / `NexModuleNetworkSource` |

Notes on individual strings:

- `private-storage` is about persistence, not secrecy.
  Storage is separated by directory per module, but module
  code runs in the host app's process — the separation is a
  contract boundary, not an operating-system sandbox. That is
  what the install confirmation is for. Sensitive data still
  needs real protection (encryption with keys the user
  controls, the Android Keystore, `lock()` discipline).
- `lan-server` almost always pairs with `foreground-service`
  and `network-state`: the server is module code, the proxy
  keeps the process alive, and `networkState` says what may
  be bound. Declare all three when all three are used.
- `image-picker` pairs with `theme` in a theme builder, but
  they are separate disclosures: picking an image and
  restyling the app are different things for a user to agree
  to.
- A module with no capabilities beyond its screen declares
  `"permissions": []`, and the confirmation honestly shows
  "none declared".

## The optional `slots` manifest field

`slots` is an optional manifest array naming the host surfaces
a module claims, from `screen`, `item-menu`, `theme`,
`foreground-service`, and (5.1) `player-controls`, `listing` and
`settings`. Host v1 ignores the field — claiming a
slot there reserves nothing, and the item-menu slot still goes
to the first installed module offering a label — but
`nxpack validate` checks the vocabulary when the field is
present, so typos fail on the build machine. Include it only
if it stays accurate; an inaccurate `slots` list is worse than
none. The binding disclosures remain `permissions` and the
code's actual behaviour.

## Forbidden imports and rules

- **Contract only.** Module code may import the Android SDK,
  the JDK, its own packages, and
  `neel.nex.player.modules.host` (`ModuleHost`, `NexModule`
  and their nested types). Nothing else from the host: no
  other `neel.nex.player.*` classes, no playback-engine
  (`org.videolan.*`) classes, no reaching into host internals
  by reflection, and no classes from other modules. If the
  contract does not offer it, the module does not do it.
  `nxpack validate` scans sources and the dex for forbidden
  references and fails the build.
- **Do not bundle the contract.** `ModuleHost`/`NexModule`
  class files must not be inside `classes.dex`; they are
  shared types supplied by the host class loader. Bundling
  copies breaks type identity and the load.
- **No native code, no extra entries.** The zip entry list is
  exhaustive. A `.so`, a second dex, a resources file or a
  stray text file refuses the package.
- **No hardcoded secrets or endpoints.** Anything
  credential-like belongs in user-entered settings or the
  Android Keystore, sealed per module — never in the dex,
  manifest, or assets, which anyone can unzip.
- **Stay in your storage.** Module data lives in the app's
  private storage under a directory named for the module. Do
  not read or write another module's data or the host's own
  files, and do not treat picker-granted files as standing
  access.
- **Respect the lifecycle.** Implement `lock()`,
  `removalPrompt()` and `onRemove()` honestly. A module that
  cannot clean up after itself must say so in its removal
  prompt.
- **Network restraint.** LAN features bind the Wi-Fi address
  only, serve same-subnet private peers only, require real
  authentication for anything beyond read-only public data,
  and stop when the host service slot stops.
- **Honest UI.** The module screen is the module's own, but it
  must not imitate host security prompts (biometric, install
  warnings) or misrepresent what a tap will do.


## Signing, key backup and author pinning

### What is signed

The signature is `SHA256withRSA` over the concatenated bytes
of, in order: `manifest.json`, `classes.dex`, `icon.png` (if
present), `banner.png` (if present), then each
`assets/<name>` in sorted bare-name order. `publickey.der` is
the matching RSA public key in X.509 DER form; the private key
never enters the package. Packages without artwork or assets
keep the legacy manifest+dex signature, so older modules still
verify; once artwork or assets are present, the extended
signature is required. The host verifies on install and on
every load, so a tampered or mis-signed file fails closed
rather than running. The author fingerprint is the SHA-256 hex
of `publickey.der`.

v1 joins the entries without their names or lengths, so the
signature alone would not notice bytes moved from one entry to
the next. Every package is therefore also checked for shape: the
dex header's size and checksum must match the entry, each PNG
must end exactly at its `IEND` chunk and each JPEG at its end
marker, and `manifest.json` must be one JSON object with nothing
around it. Keep artwork as clean PNG/JPEG files with no trailing
bytes.

**Signature v2** (`signature-v2.bin`) closes this fully. It is
`SHA256withRSA` over the text `NXSIG2` plus a newline, then one
line per entry (every entry except the two signature files),
sorted by full entry name: `<name> <length> <sha256 hex>` and a
newline. A host with the v2 verifier checks v2 whenever it is
present and ignores `signature.bin`. Add it with
`nxpack sign … --v2` or `pack.sh … --v2`; setting
`"signing": 2` in the manifest does the same and also makes the
host refuse the package if `signature-v2.bin` is ever stripped.
NexPlayer 5.0.21 and older refuse unknown entries, so they
cannot open a package that carries `signature-v2.bin`: keep v1
only until your users have a host with the v2 verifier.

### Generate a release key

Once, outside the source tree, before the first shared build.
With the kit tool (3072-bit RSA by default):

```sh
./nxpack keygen --out-prefix author
# writes author-private.pem (mode 600) and author-public.der
# prints the fingerprint
```

`--bits` accepts an even size ≥ 2048; `--force` overwrites an
existing key pair — almost never what you want, since
overwriting destroys the identity every installed copy is
pinned to. Or with `openssl`:

```sh
openssl genrsa -out author-private.pem 3072
openssl rsa -in author-private.pem -pubout -outform DER \
  -out author-public.der
sha256sum author-public.der   # the fingerprint
```

Either route produces the same formats; `pack.sh --key` and
`nxpack sign --key` accept PKCS#8 or PKCS#1 PEM private keys.

### Back the key up

The private key is the module's identity. There is no recovery
path, no reset, and no host-side override:

- **Losing it** means losing the ability to update that id,
  forever. Users would have to delete the module and install a
  new id (or the same id as a fresh trust decision — see
  pinning below), losing the update path either way.
- **Leaking it** means anyone can sign updates for the id
  that every installed copy will accept as yours. Treat it
  like a release signing key, because it is one.

So, before first publishing:

1. Keep the private key out of version control. The kit
   `.gitignore` already covers `*.pem`, `*.key`, `*.keystore`,
   `*.jks`, `*-private.*`, `.dev-key/` and `keys/`; apply the
   same rules in your own repository and check `git status`
   before every commit that touches build files.
2. Store at least two backups in different places (for
   example an encrypted archive offline and a password-manager
   secure note), with the fingerprint recorded alongside so a
   restored key can be identified.
3. Test the backup: restore it to a scratch location, pack a
   build with it, and confirm `nxpack inspect` prints the
   published fingerprint. An untested backup is a hope, not a
   backup.
4. If CI builds releases, inject the key from the CI secret
   store at build time; never commit it to the repository or
   bake it into a build image.
5. Keep the working copy access-controlled (`chmod 600`) and
   out of shared folders, chat attachments and issue reports.

### Author pinning and the community warning

On first install, the author fingerprint is **pinned to the
module id** on that device: any later package with the same id
must be signed with the same key, or the update is refused
with a different-author message. This stops a different author
from hijacking an installed module id with a look-alike update.
The pin belongs to the installed package — deleting the module
removes it, so a same-id install afterwards is a fresh trust
decision with a fresh confirmation, and any data the deleted
module kept may be picked up by whatever is installed next.
Users should treat that path with the same care as a first
install, and authors should never ask users to delete-and-
reinstall to work around a key change without explaining why.

Official modules are signed with a key whose fingerprint is
pinned inside the host; their confirmation is labelled
verified. Every other author is a **community module**: the
confirmation names the author, lists the declared permissions,
shows the first 16 hex characters of the fingerprint, and
states that the module is not verified by NexPlayer and runs
code inside it. The user must confirm; cancelling installs
nothing.

Make that decision easy to say yes to:

- accurate permissions and an honest description,
- a stable key across releases,
- the **full** fingerprint published with every release
  (release notes, project page), so users can check the
  16-character prefix on the confirmation screen against a
  source they trust,
- the same author name in the manifest and on the release
  page.

## Publishing: repository, release and file naming

There is no central store requirement: a release is a signed
`.nx` file users install through the Modules **+** picker or
open-with. The release page is part of the trust story, so
keep it accurate and stable.

**Repository.** Keep the module source in its own repository
(or a clearly separated directory), with the kit as a
dependency, not a fork. Commit `manifest.json`, sources,
artwork and assets; never commit signing keys, `.dev-key/`,
or build output. Tag releases so the shipped `.nx` can be
traced to exact source.

**File naming.** Name the shipped file
`<name>-<version>.nx` — lowercase name, manifest `version`,
`.nx` extension kept intact (`hello-1.0.0.nx`,
`midnight-teal-1.2.0.nx`). Do not ship `module.zip`,
`hello-1.0.0.nx.zip`, or a versionless `hello.nx` that users
cannot tell apart from the previous release; the extension is
also what open-with matching relies on. One file per release,
named for the version inside it — if the bytes change, the
version changes.

**Release naming.** Title the release with the module name
and version (`Hello Module 1.0.0`), tag it consistently
(`v1.0.0`), and attach the single `.nx` file. In the release
notes, state:

- what changed, in plain lines a user can act on,
- the module `id` and `versionCode`,
- the full author fingerprint (unchanged across releases —
  say so, and flag it loudly if it ever differs, because
  installed copies will refuse the update),
- the SHA-256 of the `.nx` file itself, so a download can be
  checked byte for byte,
- any permission added or removed since the last release,
  and any data migration or restart the update needs,
- the minimum contract (`contract: 1`) and that the module is
  phone-only.

**Version discipline.** Bump `version` and `versionCode` on
every release, keep `id` and key stable, and never re-upload
different bytes under an existing version. A re-signed or
rebuilt file with the same version but different bytes breaks
the checksum story and confuses update testing.


## App start, attention dot, self-update (5.1)

Needs `"minHost": 77`.

- **`ModuleHost.AppEvents`**: let your `NexModule` class implement it. `onAppStart(Context app)`
  - is called each time NexPlayer's Home or launcher screen is created, and only while Modules are on, so it can come several times a day (keep your own once-a-day and in-flight guard);
  - runs on the main thread: start your own thread for network or disk work;
  - needs no permission.
- **`host.setAttention(context, on)`** shows a red dot on the Modules tab and on your module's card. Use it for something the user should act on, such as an update waiting. It's cleared when your module is deleted.
- **`host.installAppUpdate(activity, apk)`** hands an update of **NexPlayer itself** to Android's installer.
  - It needs `"app-update"` in `permissions`.
  - The file must sit in `new File(context.getFilesDir(), "updates")`.
  - It must be NexPlayer's own package, signed with NexPlayer's own key. Anything else is refused.
  - Returns `null` once the installer opens, otherwise a plain-words reason to show the user.

## Install, update and delete lifecycle

### Install

Either the Modules section **+** picker, or opening/sharing
the `.nx` file to NexPlayer. The host verifies the package,
checks the contract version, shows the install confirmation
(official or community wording, author, permissions,
fingerprint prefix), then copies the file into private storage
read-only and loads it live — `onLoad` runs, and the card
appears on the Modules page. If the Modules section is
disabled in Settings, open-with installs nothing and says so;
the section can only be turned off while zero modules are
installed.

### Update

Install a newer package with the **same id** and the **same
signing key**, by either install route. The confirmation shows
the new version and permissions; confirming replaces the
stored `.nx`.

- **Restart to load.** If the module was already loaded, the
  old code stays in memory and the new code takes effect
  after an app restart — already-loaded classes cannot be
  swapped in place. The host tells the user this; repeat it in
  your release notes when the update matters. A module that
  was not yet loaded in this app session loads the new code
  immediately.
- **Author mismatch is refused.** Same id, different key: the
  update is rejected and the installed module is untouched.
  There is no in-place key rotation. If a key is lost, the
  honest paths are a new id, or asking users to delete and
  reinstall as a fresh trust decision — with the data
  consequences stated plainly.
- **Data is untouched.** Module data in private storage
  survives the update exactly as the old version left it.
  Migrate it in `onLoad` if the format changes, and keep
  migrations backward-tolerant: a user may skip versions, so
  migrate from any older format you ever shipped, not just
  the previous one. Write migrations to be idempotent and
  crash-safe (write new, then swap), because `onLoad` can be
  interrupted by a process kill.
- **Downgrades are your problem.** Installing an older package
  over a newer one follows the same replace-and-restart path;
  if your data format cannot go backwards, detect it in
  `onLoad` and say so in the UI instead of corrupting data.
- **Host updates** keep installed modules working as long as
  the host stays on contract v1, which grows additively only.
  Module data and applied themes survive host updates without
  a rebuild.

### Delete

From the module card's Delete control. The sequence is fixed:

1. The host force-stops the module's foreground-service slot
   (the stop callback fires with reason `delete`; stop your
   work there).
2. The host shows the module's `removalPrompt` — or the
   generic prompt when it returns `null`. This is the last
   chance to tell the user what happens to their data.
3. On confirm, `onRemove` runs on a background thread with
   progress reporting. It should undo whatever the module
   did outside its own screen: restore files it transformed,
   clear a theme it applied, remove data it promised to
   remove.
4. If `onRemove` reports any failure (`failed > 0`), the
   module and its data stay installed — fix the cause and
   retry. Report a human reason in `errorOut[0]`; a silent
   failure leaves the user with an undeletable module and no
   explanation.
5. On success the `.nx` is removed. Deleting a theme module
   also restores the previous host theme.

What happens to module data is the module's declared
behaviour: restore it, delete it, or keep it for a future
reinstall — and say which in `removalPrompt`. Data kept in
private storage survives deletion of the `.nx`, so a reinstall
can pick it up; that is a feature for settings and a hazard
for sensitive material. Do not keep data the user asked to be
rid of, and remember that a same-id reinstall after deletion
is a fresh trust decision: kept data may be read by a
different author's build if the user confirms one. Modules
holding sensitive data should delete it (or leave it sealed
behind credentials only the user holds) on removal.


## Troubleshooting

Start with `./nxpack validate <file.nx>` and
`./nxpack inspect <file.nx>` on the exact file that failed;
most refusals name themselves there before a phone is
involved.

| Symptom | Likely cause | Fix |
|---|---|---|
| **Signature / tamper refusal** — "signature does not match", install or load refused | Bytes changed after signing (edited manifest/artwork/asset, re-zipped by hand), signed with a different key than the packaged `publickey.der`, or a corrupted/truncated download | Never edit a packed `.nx`; change the source and repack. Re-download and compare the SHA-256 with the release notes. Confirm `--key` is the release key and `nxpack inspect` shows the published fingerprint |
| **Contract mismatch** — refused naming both contract versions | `manifest.contract` is not `1` (a module version typed into the wrong field is common), or the host predates contract v1 | Set `"contract": 1`; keep module versioning in `version`/`versionCode`. Update the host app if it is older than the contract |
| **Forbidden import** — `nxpack validate` flags a host-internal reference, or the module fails to load | Importing `neel.nex.player.*` beyond `modules.host`, playback-engine classes, another module's classes, or reaching internals by reflection; or bundling `ModuleHost`/`NexModule` into the dex | Use only the contract slots. If the contract does not offer it, the module does not do it. Dex only your own classes — `pack.sh`/`packNx` already exclude the contract |
| **Oversized package or entry** — refused as too large | Package > 64 MiB, icon > 512 KiB or > 1024×1024, banner > 2 MiB or > 2048×1024, an asset > 4 MiB, assets together > 8 MiB, an empty asset, or a non-PNG renamed to `.png` | Recompress/resize artwork to the caps (512×512 icon and 1024×512 banner are plenty), shrink or split assets, remove stray files from `assets/`. `nxpack inspect` lists every entry size |
| **Unexpected entry** — refused before install | Extra files in the zip: `.so`, second dex, resources, `__MACOSX`, editor backups, a `keys/` folder packed by hand | Ship exactly the package-table entries. Pack with `pack.sh`/`packNx`/`nxpack sign` instead of zipping by hand |
| **Open-with does not suggest NexPlayer** | The file manager hands over a document with no `.nx` filename (opaque `content://` id, generic MIME type), the extension was changed (`.nx.zip`, `.zip`), or another app is the remembered default | Use the Modules **+** picker — it always works. Keep the shipped name `<name>-<version>.nx`. Try sharing the file to NexPlayer instead. Clear the other app's "open by default" in Android settings if it hijacks the type. This is an Android intent-matching limit, not a package fault |
| **Modules section missing / install says modules are off** | The Modules section is disabled in Settings (only possible while zero modules are installed), or the TV variant is being used | Enable the Modules section in Settings, then install. Modules are phone-only; the TV variant does not load `.nx` packages |
| **Update installed but old behaviour remains** — restart needed | The module was already loaded; replaced code loads after an app restart | Restart NexPlayer fully (swipe it away / force-stop, then reopen). State the restart in release notes. If it persists after a restart, check the card version — the old file may have been installed again |
| **Author mismatch** — "signed by a different author key", update refused | Packed with the dev key instead of the release key (or a regenerated `.dev-key/`), the wrong `--key`, or a genuinely different author | Repack with the original release key; compare `nxpack inspect` fingerprints. Never ask users to delete-and-reinstall to bypass this without explaining the fresh trust decision and data consequences. If the key is lost, see [key backup](#signing-key-backup-and-author-pinning) — the id cannot be updated |
| **Entry class not found / does not implement the contract** | `entry` does not match the compiled class (package renamed, typo), the class is not public, or it lacks a public no-argument constructor | Make manifest `entry`, source package and class name agree exactly; keep the class public with a public no-arg constructor implementing `NexModule` |
| **Theme refused, or colours changed after applying** — contrast guard | A named signed asset is missing/oversized, a user image is invalid, or palette text roles fall below the host contrast floor (text 4.5:1, secondary/focus 3:1) and are raised before storing | Check asset names against `assets/` contents and the size caps; prefer `applyUserThemeDetailed` for a specific error. Choose palette pairs that pass contrast on their own — the guard is a floor, not a designer — and test over the actual wallpaper in blur and solid modes. See [THEMES.md](THEMES.md) |
| **Foreground service refused** — `startModuleService` returns `false`, or the slot stops | Android refused a background start, the auto-off timer fired, Wi-Fi changed/was lost, the user tapped notification Stop, or the system killed the process | Start the service from a user action on the module screen, check the return value, and never claim background running when it is `false`. Handle every stop reason (`user`, `timer`, `network`, `delete`, `system`) by stopping your work in the callback. There is no boot/alarm restart — the user reopens the module |
| **Item-menu entry never appears** | Another installed module already holds the single item-menu slot, or `itemMenuLabel()` returns `null` | Expected behaviour: only the first module offering a label gets the slot. Keep the feature reachable from your screen; declare `item-menu` regardless |
| **Biometric unavailable** | No biometric enrolled, hardware absent, or lockout | Show `biometricUnavailableNote(activity)` verbatim, offer the module's documented alternative (if any), and never silently skip the gate |
| **`android.jar` / `d8` not found** at pack time | `ANDROID_HOME` unset or pointing at an SDK without a platform/build-tools | Install an SDK platform + build-tools, set `ANDROID_HOME` (or `sdk.dir` in `local.properties`), or pass `--android-jar`. Verify with the prerequisite checks in step 1 |
| **Delete keeps failing** | `onRemove` returns `failed > 0` — a file it must restore is locked/missing, or the cleanup itself errors | The module staying installed is by design. Surface the reason via `errorOut[0]`, make cleanup retry-safe and idempotent, and test delete with real data present before release |

## Publishing checklist

1. Stable `id`, stable release signing key, key backed up and
   restore-tested, full fingerprint published.
2. `version`/`versionCode` bumped; `contract` is `1`; file
   named `<name>-<version>.nx`.
3. Permissions declare exactly the capabilities used — no
   more, no less.
4. Icon/banner/assets inside the size caps; package well under
   64 MiB; entry list exactly as specified.
5. No bundled contract classes, no host-internal imports, no
   secrets in the package, no key material in the repository.
6. `nxpack validate` and `nxpack inspect` pass on the exact
   file being shipped; SHA-256 recorded.
7. Installed and exercised from a clean state using the
   [test checklist](#11-test-checklist): install confirmation,
   first open, update over the previous release with data,
   delete with data present.
8. Release notes state what changed, repeat the author
   fingerprint and file checksum, and call out permission
   changes, migrations and any restart needed.
9. Ship the `.nx` file itself; users install it through the
   Modules **+** picker or open-with. The release page is part
   of the trust story — keep it accurate.

See also: [LIMITS.md](LIMITS.md) for the can/cannot summary,
[THEMES.md](THEMES.md) for theme modules,
[`templates/hello-module/`](../templates/hello-module/) and
[`templates/theme-module/`](../templates/theme-module/) for
starter code, [`plugin/README.md`](../plugin/README.md) for
the packers, [`nexmodule-api/README.md`](../nexmodule-api/README.md)
for the contract sources, and
[`examples/README.md`](../examples/README.md) for prebuilt
example packages.
