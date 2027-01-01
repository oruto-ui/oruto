# Oruto Launcher

A bilingual, offline game launcher showcase for Java 25. Accounts, installations, saves, downloads and crash reports are simulated. All edits and exported package manifests live in memory until the window closes. The launcher never starts a game, downloads packages or changes local installations.

## Run

From the repository root, use the Gradle wrapper.

```sh
./gradlew :examples:launcher:run
./gradlew :examples:launcher:runWeb
./gradlew :examples:launcher:smoke
./gradlew :examples:launcher:shadowJar
./gradlew :examples:launcher:shadowJarSmoke
./gradlew :examples:launcher:check --configuration-cache
```

The web task serves a JVM-hosted session on port 8080. The executable JAR supports the common platform, backend, theme and locale flags.

```sh
java -jar examples/launcher/build/libs/oruto-launcher-all.jar --theme=dark --locale=zh-CN
```

## Explore

| Workspace | Try it | Oruto modules |
| --- | --- | --- |
| Home | Switch installations, launch and open the running console. | `oruto-core`, `oruto-widgets` |
| Instances | Sort 256 mod rows, drop the sample JAR, inspect a world or export a modpack. | `oruto-widgets-collection`, `oruto-widgets-filechooser` |
| Downloads | Queue several packages, pause one and compare throughput with its rolling average. | `oruto-charts`, `oruto-core` |
| Accounts & skins | Orbit by dragging, zoom with the wheel and try different poses, outfits and arm widths. | `oruto-3d` |
| Tools | Simulate a crash, apply the suggested repair or edit typed NBT values and undo changes. | `oruto-terminal`, `oruto-widgets-collection` |
| Settings | Browse virtual JDKs, set transfer limits, switch languages and compare three design systems. | `oruto-i18n`, `oruto-theme-spectrum2`, `oruto-theme-material3`, `oruto-theme-fluent2` |

The skin studio starts in a static pose. Its animation clock pauses when hidden or when motion is reduced. Active downloads and a running game continue in the background. Stop the game and finish or pause the queue to return to idle.
