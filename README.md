# Oruto

**Oruto** (`org.glavo.oruto`) is a pure-Java, cross-platform, low-footprint UI framework built on **Java 25** and **JPMS**.

## Highlights

- **Pure-Java Engine, Zero Bundled Native Binaries**: Font parsing and shaping, image codecs, 2D/3D software rasterization, shader IR compilation, and reactive UI state are pure Java. Native platform and GPU backends bind system libraries directly via Java 25 FFM.
- **Zero Runtime Reflection & AOT-Ready**: Standard `ServiceLoader` discovery and GraalVM reachability metadata support `native-image` and `jlink`.
- **Zero `java.desktop` in Core & SPI**: Core modules depend only on `java.base`, with optional Swing embedding isolated in `oruto-platform-swing`.
- **Zero Idle Cost & Deep Hibernation**: No periodic wakeups when idle or occluded; off-screen branches hibernate while preserving state, and hibernated windows release GPU resources down to 0 B framework VRAM.
- **Declarative UI & Fine-Grained Reactivity**: Immutable short-named widgets (`Flex`, `Box`, `Text`, `ActionButton`, `Dialog`, ...) backed by unboxed `Signal`s, reusable `WidgetDirective`s, and retained widget trees.
- **Multi-Platform & Modular Themes**: Runs on Windows, macOS, Linux (Wayland/X11/KMS), Android, terminal TUI, and browser Web/Wasm (with PWA support). Ships with a Spectrum 2 default visual baseline plus optional Material Design 3, Fluent 2, and full Spectrum 2 theme modules.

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

Oruto is organized into strictly isolated JPMS modules so applications only pull the subsystems they use (optional modules such as themes, charts, 3D, canvas, document editing, file chooser, particles, terminal, audio, media, and WebView stay out of the core closure). See [Architecture & Module Graph](docs/architecture.md#23-deployment--shrinkability-profiles) for details.

| Profile | Core Dependencies | Omitted Heavy Subsystems |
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
