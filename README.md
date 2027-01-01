# Oruto

**Oruto** (`org.glavo.oruto`) is a pure-Java, cross-platform UI framework built on **Java 25** and **JPMS**.

## Highlights

- **Pure Java, Zero Bundled Native Libraries**: The engine is written in pure Java and binds OS and GPU APIs directly via Java 25 FFM—no `.dll`, `.so`, or `.dylib` binaries to ship, naturally portable across CPU architectures, and effortless to bundle with Shadow JAR or `jlink`.
- **Compact & Modular**: The minimal core runtime is only a few MiB with no `java.desktop` dependency. Heavy subsystems (charts, 3D, rich document editing, WebView, terminal, audio/media, extra themes) live in isolated JPMS modules—pay only for what you use.
- **Low Footprint & Zero Idle Cost**: Built for low CPU and memory overhead with steady-state zero-allocation render paths and fine-grained damage updates. Idle and occluded windows schedule zero periodic wakeups, and hibernated windows release GPU resources down to 0 B of framework VRAM.
- **Rich Controls & Customizable Themes**: Ships with a Spectrum 2 default visual baseline plus optional theme modules providing comprehensive coverage of **Spectrum 2**, **Material Design 3**, and **Fluent 2**, alongside built-in support for embedded WebViews, rich text and code editors, virtualized tables/trees, charts, 3D viewports, file choosers, and embedded terminals.
- **AOT & GraalVM Ready**: Reflection-free `ServiceLoader` discovery and bundled GraalVM reachability metadata make compiling standalone `native-image` binaries straightforward.
- **Broad Cross-Platform & Embedding Support**: Consistent visuals across every target with full access to native platform capabilities:
  - **Desktop**: **Windows XP – Windows 11+** (32- and 64-bit, including Encore `stdcall` FFM support, D3D11/Vulkan/OpenGL, and classic Win32 fallbacks), **macOS 10.10+** (Apple Silicon & Intel, Metal 10.11+ and `CALayer` CPU fallback), **Linux & BSD** (FreeBSD, OpenBSD, NetBSD via native Wayland and X11), and **Haiku** (via SDL3).
  - **Mobile**: **Android** (API 26+) compiled natively via GraalVM `native-image`.
  - **Web & PWA**: Compile to browser-local **WebAssembly** (experimental, no client JVM required—runs in modern browsers including HarmonyOS and installs as an offline **PWA**), or run on any Java 25 host and render full native-backed apps to the browser via **JVM Web** (also PWA-ready).
  - **Embedded & Terminal**: Direct Linux/FreeBSD **DRM/KMS** full-screen GUI without a desktop environment, plus native **TUI** rendering inside terminals.
  - **Host Embedding**: Embed into existing **Swing** applications (`oruto-platform-swing`) or integrate into games (such as Minecraft) and external renderers via headless and shared-texture surfaces.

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
