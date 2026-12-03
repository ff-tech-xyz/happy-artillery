# Happy Artillery 1.3.0 Structure

One jar for Fabric and NeoForge, Minecraft 26.1 to 26.3. The annotated tree is the complete
source-controlled shape. Gameplay lives in `common/` and only uses vanilla Minecraft, compiled once
against 26.3. `fabric/` and `neoforge/` hold only each loader's start-up, event wiring and
saved-state storage. The root build merges both loader jars into one file, and
`tools/LinkCheck.java` proves that file only uses game code present in every supported version.

```text
happy-artillery/
├── common/
│   ├── build.gradle
│   │   # Vanilla-only compile (NeoForm 26.3) that the loader projects take their sources from.
│   └── src/main/
│       ├── java/xyz/pyrehaven/happyartillery/
│       │   ├── HappyArtillery.java
│       │   │   # Composition root: the Registrar seam each loader implements, the reload command,
│       │   │   # durable Overworld-game-time context, sole player tick driver, UUID-resolution access,
│       │   │   # use/block/entity callbacks, ghast-load callback, and bounded player-availability
│       │   │   # wake-up; no gameplay policy and no loader classes.
│       │   ├── SavedState.java
│       │   │   # The one place GhastState and RiderState are read from and written to entities;
│       │   │   # the running loader installs its attachment storage here at start-up.
│       │   ├── Config.java
│       │   │   # Sole config schema/codec, released-flat-config migration, defaults, individual overrides,
│       │   │   # validation, backup/replacement, and atomic live-value owner; preserves exact bytes for
│       │   │   # successful current sparse loads/reloads, while unsupported legacy settings fail safely.
│       │   ├── BiomeClass.java
│       │   │   # Sole dimension/temperature classifier and finite heat-profile selector.
│       │   ├── GhastState.java
│       │   │   # Immutable persistent Happy Ghast value/codec: heat anchor plus independent
│       │   │   # fire-ready and cry-ready ticks, paired pending-detonation deadline/rider identity, and
│       │   │   # shared saturated seconds-to-tick deadline arithmetic.
│       │   ├── Heat.java
│       │   │   # Pure heat authority: anchored, non-double-counted profile cooling, firing window,
│       │   │   # shot addition, and the codebase's only heat-limit comparison.
│       │   ├── RiderState.java
│       │   │   # Immutable persistent player value/codec for ridden-ghast identity,
│       │   │   # input deduplication, and HUD dirty-check state only.
│       │   ├── Components.java
│       │   │   # Sole fire/cry marker codec/helper owner using namespaced vanilla CUSTOM_DATA with
│       │   │   # control type, owner UUID, and ride UUID; preserves unrelated custom data.
│       │   ├── Controls.java
│       │   │   # Sole control owner: enabled-aware atomic free-slot allocation, marked block-use policy,
│       │   │   # one bounded active-pilot inventory snapshot, held admission, cleanup, and ride transitions.
│       │   ├── Abilities.java
│       │   │   # Sole fire/cry/detonation gate, truthful effect/removal outcome, mouth-origin collision-clear launch,
│       │   │   # and UUID-only fuse-task owner; resolves entities at execution, isolates due tasks,
│       │   │   # consumes pending state durably, and owns vanilla fireballs, effects, sound, and removal.
│       │   ├── Hud.java
│       │   │   # Sole typed boss/action-bar/warning presentation path for pilots and read-only passengers;
│       │   │   # consumes shared control/effective-cooling context, rounds rate text only, and owns bounded display handles.
│       │   ├── Feedback.java
│       │   │   # Sole visible rejection to action-bar/sound mapping; cooldown and authorization stay silent.
│       │   └── mixin/
│       │       ├── PlayerDropMixin.java
│       │       │   # Observes ServerPlayer.drop(ItemStack, boolean, Prediction) at RETURN and discards
│       │       │   # returned marked ItemEntity drops while leaving ordinary drops unchanged.
│       │       ├── ExternalContainerMixin.java
│       │       │   # Transforms Slot.set(ItemStack) writes, consuming marked controls outside their
│       │       │   # owner's inventory, including inventory and table crafting inputs.
│       │       ├── BundleContentsMixin.java
│       │       │   # Delegates bundle insertion eligibility to Controls before vanilla accepts a stack.
│       │       ├── HeldProjectileMixin.java
│       │       │   # Wraps the ammo test to exclude marked controls from projectile-weapon held-ammunition selection.
│       │       └── PlayerProjectileMixin.java
│       │           # Excludes marked controls from player-inventory ammunition selection while allowing
│       │           # the search to continue to ordinary compatible ammunition.
│       └── resources/
│           ├── happy-artillery.mixins.json
│           │   # Declares the narrow mixins with their fail-closed injection requirements (both loaders).
│           └── assets/happy-artillery/icon.png
│               # Packaged Happy Artillery icon.
├── fabric/
│   ├── build.gradle
│   │   # Loom build of common + Fabric start-up, Fabric API, and the JUnit suite.
│   └── src/
│       ├── main/
│       │   ├── java/xyz/pyrehaven/happyartillery/fabric/
│       │   │   ├── HappyArtilleryFabric.java
│       │   │   │   # Fabric entrypoint and Registrar: Fabric API commands, use callbacks, entity load,
│       │   │   │   # join/disconnect, end-of-tick, and server start/stop events.
│       │   │   └── FabricSavedState.java
│       │   │       # Fabric data attachments for GhastState/RiderState under the 1.2 ids, so existing
│       │   │       # Fabric worlds keep their saved heat, cooldowns and rider state.
│       │   └── resources/fabric.mod.json
│       │       # Fabric identity, 26.1–26.3 range, entrypoint, mixins, version, and icon.
│       └── test/java/xyz/pyrehaven/happyartillery/
│           ├── ConfigTest.java
│           │   # Config defaults, individual overrides, removed/unknown-key rejection, validation,
│           │   # rename diagnostics, path-aware type errors, cooling-theme thresholds/colors,
│           │   # sparse-byte preservation, released-config migration/backup, missing-file publication,
│           │   # reference parity, registry-lifecycle resolution, and reload-failure contract.
│           ├── BiomeClassTest.java
│           │   # Dimension identity, custom-dimension, temperature-edge, and profile tests.
│           ├── HeatTest.java
│           │   # Curves, anchored non-double cooling, firing window, restart/unload gaps,
│           │   # and exact detonation-edge tests.
│           ├── PersistenceTest.java
│           │   # Ghast/Rider fresh values, codecs, immutable attachment replacement, durable tick anchors,
│           │   # ride identity, input tick, and HUD-cache round trips with no ItemStack/index persistence.
│           ├── ControlsTest.java
│           │   # Owner/ride marker identity, atomic allocation, bounded snapshot, held admission,
│           │   # same-player mobility, outbound consumption, cleanup, no-overwrite, and dedup tests.
│           ├── AbilitiesTest.java
│           │   # Fire/cry gates, truthful outcomes, vanilla fireballs, shared collision clearance,
│           │   # UUID-only failure-isolated fuse scheduling/resolution, wake-up, and detonation tests.
│           ├── HudTest.java
│           │   # Typed pilot/passenger presentation, effective-rate text/colors, control-warning
│           │   # priority, dirty checks, throttling, particles, snapshot sharing, and teardown tests.
│           └── HappyArtilleryIntegrationTest.java
│               # Registration uniqueness, one-driver ordering, actor-local callbacks, one snapshot per
│               # active pilot, pilotless-rider cleanup, no world/container/entity scan, and complete wiring
│               # on both loaders.
├── neoforge/
│   ├── build.gradle
│   │   # ModDevGradle build of common + NeoForge start-up.
│   └── src/main/
│       ├── java/xyz/pyrehaven/happyartillery/neoforge/
│       │   ├── HappyArtilleryNeoForge.java
│       │   │   # NeoForge @Mod entry and Registrar: the same events as Fabric through NeoForge's bus.
│       │   └── NeoForgeSavedState.java
│       │       # NeoForge data attachments for GhastState/RiderState.
│       └── resources/META-INF/neoforge.mods.toml
│           # NeoForge identity, 26.1–26.3 range, server-side-only display test, and mixins.
├── build-logic/
│   ├── build.gradle
│   │   # Groovy convention-plugin build.
│   └── src/main/groovy/
│       ├── multiloader-common.gradle
│       │   # Shared Java 25 toolchain, jar manifest/license, and metadata expansion.
│       └── multiloader-loader.gradle
│           # Feeds common sources and resources into each loader project.
├── tools/
│   ├── LinkCheck.java
│   │   # Proves the merged jar only uses game code that exists in every supported version.
│   └── server-smoke.py
│       # Boots a real Fabric and NeoForge dedicated server for every supported version with the
│       # merged jar, runs /ha reload and summons a Happy Ghast, then checks the log.
├── AGENTS.md
│   # Repository routing, structure, commit, verification, and runtime rules.
├── ARCHITECTURE.md
│   # This complete ownership tree.
├── FEATURES.md
│   # Settled behavior and compatibility/regression contract.
├── MIGRATION_PLAN.md
│   # Historical rebuild record; not a second active behavior or execution authority.
├── docs/
│   └── happy-artillery-config.jsonc
│       # Documentation-only annotated admin reference kept in parity with Config defaults; runtime
│       # remains strict JSON and does not parse this file.
├── README.md
│   # Installation, controls, configuration, and supported-version documentation.
├── CHANGELOG.md
│   # Public released-version history, not intermediate rewrite state.
├── LICENSE
│   # Complete MIT License text packaged into the artifact.
├── .gitignore
│   # Excludes generated Gradle, IDE, run, world, log, and jar output.
├── BUILD_PLAN.md
│   # Phased Minecraft 26.3 upgrade checklist and verification boundary.
├── build.gradle
│   # Root build: mergedJar (one jar for both loaders) and linkCheck across supported versions.
├── gradle.properties
│   # Pinned Minecraft, supported range, Fabric, NeoForge, Java-facing, and artifact values.
├── settings.gradle
│   # Plugin-resolution repositories, build-logic, and the common/fabric/neoforge projects.
├── gradlew
│   # Unix Gradle wrapper launcher.
├── gradlew.bat
│   # Windows Gradle wrapper launcher.
└── gradle/
    └── wrapper/
        ├── gradle-wrapper.jar
        │   # Source-controlled Gradle wrapper bootstrap.
        └── gradle-wrapper.properties
            # Pinned Gradle distribution and wrapper settings.
```
