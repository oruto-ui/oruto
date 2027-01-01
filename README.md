# Oruto

**Oruto** (`org.glavo.oruto`) is a pure-Java, cross-platform UI framework built on **Java 25** and **JPMS**.

## Highlights

- **Pure Java, Zero Native Binaries**: Pure-Java engine with no bundled native libraries—portable across architectures and easy to package with Shadow JAR or `jlink`.
- **Compact & Modular**: A few-MiB core with no `java.desktop` dependency. Heavy features live in optional JPMS modules, so you only ship what you use.
- **High-Performance Rendering**: Hardware GPU acceleration across desktop, mobile, and Web, paired with a high-performance CPU rasterizer for smooth rendering even without a GPU.
- **Low Footprint & Zero Idle Cost**: Designed for low CPU and memory usage with zero wakeups when idle and automatic resource release when backgrounded—well suited for embedded devices such as Raspberry Pi.
- **Rich Controls**: Complete set of everyday UI controls alongside optional advanced components—WebView, rich text and code editors, virtualized tables and trees, docking workspaces, file choosers, and embedded terminals.
- **Customizable Themes & Appearance**: Lookless, customizable styling with built-in **Spectrum 2**, **Material Design 3**, and **Fluent 2** themes, plus light, dark, high-contrast, and adaptive appearance support.
- **Typography, Graphics & Media**: International typography (RTL, CJK, vertical scripts, color emoji, and web fonts), 2D/3D graphics, charts, particle systems, SVG, interactive canvas, vector PDF export, and audio/media playback.
- **AOT Ready**: Built for GraalVM `native-image` without runtime reflection.
- **Cross-Platform & Embeddable**: Consistent visuals across every target while keeping native OS integration:
  - **Windows**: Windows XP through Windows 11 and beyond.
  - **macOS**: OS X 10.10 through macOS 27 and beyond.
  - **Linux, FreeBSD, AIX, Solaris & Unix-like**: Native **Wayland** and **X11** support across XDG-compatible platforms.
  - **Haiku OS**: Desktop support extending to niche operating systems.
  - **Android**: Native mobile support via GraalVM `native-image`.
  - **Web & PWA**: Compile to browser-local WebAssembly (experimental, no client JVM required—works in modern browsers including HarmonyOS) or stream full native-backed apps from the JVM to a browser, both installable as PWAs.
  - **Embedded & Terminal**: Direct Linux/FreeBSD DRM/KMS GUI without a desktop environment, plus native terminal TUI.
  - **Host Embedding**: Embed into Swing apps, games (such as Minecraft), or custom renderers.

## Minimal Example

```java
import org.glavo.oruto.base.reactive.IntSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.View;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.widgets.ActionButton;
import org.jetbrains.annotations.NotNullByDefault;

@NotNullByDefault
public record CounterView(IntSignal count) implements View {
    @Override
    public WidgetSource build(BuildContext cx) {
        return Flex.column(
                Text.of(Signal.computed(() -> "Count: " + count.get())),
                Flex.row(
                        ActionButton.of("Decrement", () -> count.set(count.peek() - 1)),
                        ActionButton.of("Increment", () -> count.set(count.peek() + 1))
                ).gap(8f)
        ).gap(12f);
    }
}
```

## Development Builds

Development snapshots of all modules and `oruto-bom` are published from `main` to [Glavo/snapshot](https://cnb.cool/Glavo/snapshot), versioned by the 7-character commit SHA:

```kotlin
repositories {
    maven("https://maven.cnb.cool/Glavo/snapshot/-/packages/") {
        content { includeGroup("org.glavo.oruto") }
    }
    mavenCentral()
}

dependencies {
    implementation(platform("org.glavo.oruto:oruto-bom:<short-sha>"))
    implementation("org.glavo.oruto:oruto-app")
    implementation("org.glavo.oruto:oruto-widgets")
}
```

## Building & Examples

Requires **Java 25+** and the included **Gradle 9** wrapper:

```sh
# Full verification (tests, architecture checks, and smoke checks)
./gradlew check --configuration-cache

# Run examples
./gradlew :examples:gallery:runGallery
./gradlew :examples:gallery:runWebGallery
./gradlew :examples:launcher:run
./gradlew :examples:chat:run
./gradlew :examples:tui-demo:runTuiDemo
./gradlew :examples:android-demo:run
./gradlew :examples:benchmark:run
```

## Deployment Profiles

Oruto is split into isolated JPMS modules so applications pull only the subsystems they need—optional modules such as themes, charts, 3D, canvas, document editing, file chooser, particles, terminal, audio, media, and WebView stay out of the core closure. See [Architecture & Module Graph](docs/architecture.md#23-deployment--shrinkability-profiles) for details.

| Profile | Core Dependencies | Omitted Subsystems |
| :--- | :--- | :--- |
| **Minimal Core** | `oruto-app`, `oruto-core`, `oruto-theme`, one renderer | `oruto-widgets*`, `oruto-svg`, unused renderer, `oruto-charts*`, `oruto-3d` |
| **Pure Terminal TUI** | `oruto-core`, `oruto-theme`, `oruto-tui`, `oruto-tui-native` | `oruto-render-cpu`, `oruto-render-gpu`, `oruto-widgets*`, `oruto-svg`, `oruto-3d` |
| **CPU-Only Desktop** | `oruto-app`, optional `oruto-widgets`, `oruto-render-cpu`, `oruto-platform-sdl3` | `oruto-render-gpu`, `oruto-shader`, `oruto-gpu-*`, `oruto-svg`, `oruto-3d` |
| **Wasm / Android Mobile** | `oruto-app-wasm` (or `oruto-app` + `oruto-platform-android`), one renderer, core `oruto-widgets` | Unused renderer, `oruto-svg`, `oruto-widgets-editor`, `oruto-widgets-collection`, `oruto-charts*` |
| **Full Desktop Studio** | Full suite (as in `:examples:gallery`) | None |

## Documentation

- [Architecture & Module Graph](docs/architecture.md)
- [Platform Notes & Capability Matrix](docs/platform-notes.md)
- [Oruto on Android (API 26+)](docs/android.md)
- [Software Rasterizer Performance](docs/software-rasterizer-performance.md)
- [Oruto Gallery Example](examples/gallery/README.md)
- [Oruto Launcher Example](examples/launcher/README.md)
- [Localization (`oruto-i18n`)](modules/oruto-i18n/README.md)
- [Wasm Applications (`oruto-app-wasm`)](modules/oruto-app-wasm/README.md)
- [Font Conformance Suite (`oruto-font-conformance`)](internal/oruto-font-conformance/README.md)
