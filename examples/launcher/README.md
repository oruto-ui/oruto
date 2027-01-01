# Oruto Launcher

A bilingual, offline game launcher showcase built on Java 25. Accounts, installations, worlds, downloads, and crash reports are simulated in memory—the launcher never spawns external processes, downloads files, or modifies local directories.

## Run

From the repository root:

```sh
./gradlew :examples:launcher:run
./gradlew :examples:launcher:runWeb
./gradlew :examples:launcher:smoke
./gradlew :examples:launcher:shadowJar
./gradlew :examples:launcher:shadowJarSmoke
./gradlew :examples:launcher:check --configuration-cache
```

`runWeb` serves a JVM-hosted session on port 8080. The executable shadow JAR accepts the standard platform, backend, theme, and locale flags:

```sh
java -jar examples/launcher/build/libs/oruto-launcher-all.jar --theme=dark --locale=zh-CN
```

## Workspaces

| Workspace | Highlights | Oruto Modules |
| :--- | :--- | :--- |
| **Home** | Switch installations, simulate a launch, and jump to the live console. | `oruto-core`, `oruto-widgets` |
| **Instances** | Filter and sort 256 mods, drop a sample JAR, inspect a world, or export a modpack. | `oruto-widgets-collection`, `oruto-widgets-filechooser` |
| **Downloads** | Queue concurrent downloads, pause or cancel tasks, and watch live throughput vs. rolling average. | `oruto-charts`, `oruto-core` |
| **Accounts & Skins** | Orbit and zoom the 3D voxel model and switch poses, outfits, capes, and arm widths. | `oruto-3d` |
| **Tools** | Simulate a crash, apply one-click repairs, or edit typed NBT trees with undo/redo. | `oruto-terminal`, `oruto-widgets-collection` |
| **Settings** | Browse virtual JDKs, tune download limits, switch languages, and compare all three design systems. | `oruto-i18n`, `oruto-theme-{spectrum2,material3,fluent2}` |

The 3D skin studio starts in a static pose and pauses animation automatically when hidden or when reduced motion is enabled. Active downloads and running simulated launches continue in the background until stopped, paused, or completed, after which the app returns to zero idle wakeups.
