# nexmodule-api — NexPlayer module contract v1

The only host types a `.nx` module may compile against. Package is
`neel.nex.player.modules.host`, identical to the host, so the dex
references resolve against the host classloader at load time
(the loader's parent is the app classloader; contract types are
shared, module classes stay out of the APK).

## Contents (extracted verbatim from the test host)

Extracted from the NexPlayer host source (not part of this kit);
the host copy is the source of truth.

| File | Role |
|---|---|
| `src/main/java/neel/nex/player/modules/host/NexModule.java` | Entry-point interface every module implements |
| `src/main/java/neel/nex/player/modules/host/ModuleHost.java` | Host services: palette/theme, slots, play-for-me, pickers, network state, foreground-service proxy, biometric; 5.1: feature switches, player calls and events |
| `src/main/java/neel/nex/player/modules/host/NexModulePlayerControls.java` | 5.1 optional: player swipes and tool buttons |
| `src/main/java/neel/nex/player/modules/host/NexModuleBrowser.java` | 5.1 optional: hide/label folder-listing entries |
| `src/main/java/neel/nex/player/modules/host/NexModuleSettings.java` | 5.1 optional: settings page under the feature switches |

All files are byte-for-byte copies of the host files (5.1 parts need `"minHost": 77`). Contract
v1 evolves **additively only** (`ModuleHost.CONTRACT_VERSION = 1`):
new methods/nested types may appear, existing signatures never
change, so an already-installed module keeps working on a newer
host. When the host contract grows, re-copy these files —
do not edit them here.

## Deliberately NOT included

- `ModuleRegistry.java` — host-side slot hooks; it imports host
  internals (`ModuleLoader`, `ModuleScreenActivity`). Modules
  never call it.
- `NxPackage.java` — the host's package verifier implementation.
  Its limits/format are mirrored by `../nxpack`; makers do not
  compile against it.

Any other `neel.nex.player.*` or `org.videolan.*` reference from
module code is a host internal and is refused by `nxpack validate`.

## Build

```sh
./build.sh        # javac + $ANDROID_HOME/platforms/android-*/android.jar
# -> build/libs/nexmodule-api.jar
```

Needs a JDK and an Android SDK platform (`android.jar`): set
`JAVA_HOME`/`ANDROID_HOME`, or override with `ANDROID_JAR=/path`.

## Use from a module

Compile **against** the jar, dex **only your own classes**:

```sh
javac -cp android.jar:nexmodule-api.jar -d classes <your sources>
d8 --classpath classes --lib android.jar --min-api 23 \
   --output dex <your .class files only>
```

Never put `ModuleHost`/`NexModule` classes into `classes.dex`:
the host supplies them, and a bundled copy would be a different
type than the host's. The manifest `entry` class must be public
with a public no-arg constructor and implement `NexModule`; the
host instantiates it reflectively and refuses anything else.
