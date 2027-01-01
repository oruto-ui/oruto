# Oruto

**Oruto** (`org.glavo.oruto`) is a pure-Java, cross-platform, low-footprint UI framework built on **Java 25** and **JPMS**.

## Design Pillars

- **Pure-Java Engine, Zero Bundled Native Binaries**: Font parsing, shaping and layout, pure-Java image codec plugins, 2D/3D software rasterization, shader IR compilation, and reactive UI state are pure Java. Native platform and GPU backends bind system libraries directly via Java 25 FFM and never bundle `.dll`, `.so`, or `.dylib` binaries.
- **Zero Runtime Reflection & AOT-Ready**: Standard `ServiceLoader` discovery with constant `Class` literals and canonical GraalVM `reachability-metadata.json` keep Oruto compatible with GraalVM 25 `native-image` (Tier 2 AOT) and `jlink`.
- **Zero `java.desktop` in Core & SPI**: Core modules depend only on `java.base` (Swing embedding is isolated in the optional `oruto-platform-swing` bridge), enforced automatically by `:oruto-arch-checks`.
- **Zero Idle Cost & Deep Hibernation**: Zero periodic wakeups when idle or occluded; `Activity` hibernates off-screen branches while preserving state, and `HIBERNATED` releases swapchains, atlases, and GPU devices down to **0 B** framework VRAM.
- **Fine-Grained Unboxed Reactivity & Declarative UI**: Immutable Flutter-style short-named widgets (`Flex`, `Box`, `Text`, `ActionButton`, `Dialog`, `ButtonMatrix`, `Portal`, `Suspense`, ...) pair with an intrusive zero-map reactive graph of unboxed `Signal`s, zero-wrapper `WidgetDirective`s (`clickable`, `toggleable`, `selectable`), on-demand synchronous `InteractionSource` / `Indication`, transactional controllers, and retained `*Widget` nodes with zero monolithic `*UI` facades.
- **Three Design Systems with a Spectrum 2 Default Visual Baseline**: `oruto-theme` and `oruto-widgets` keep public APIs design-system-neutral while following a Spectrum 2 visual baseline out of the box (preserving `Themes.darkOled()`, `Themes.ePaper()`, and high-contrast presets). Optional theme modules add full design-system customization and exclusive components: `oruto-theme-spectrum2` (7 official accents, `DARKEST` workstation palette, and Spectrum 2 extensions), `oruto-theme-material3` (HCT dynamic color, Expressive motion, and 26+ MD3 components), and `oruto-theme-fluent2` (elevation borders, reactive Acrylic/Mica, and WinUI 3 components).
- **Installable Web & Wasm PWA Delivery**: Both browser-local Wasm distributions (`:examples:gallery:webDist`) and JVM-hosted web apps (`oruto-platform-web` with `WebPWAConfig`) ship progressive Web App manifests and Service Workers so a single standard web build runs both in ordinary browser tabs and as an installable standalone PWA.

## Minimal Declarative Example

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

## Requirements & Quick Commands

- **Java 25+** and the **Gradle 9** wrapper included in the repository.

```sh
# Full verification (tests, static architecture & AOT guardrails, smoke checks)
./gradlew check --configuration-cache

# Run examples
./gradlew :examples:gallery:runGallery
./gradlew :examples:gallery:runWebGallery
./gradlew :examples:chat:run
./gradlew :examples:launcher:run
./gradlew :examples:tui-demo:runTuiDemo
./gradlew :examples:android-demo:run
./gradlew :examples:benchmark:run
```

## Development builds

Each push to `main` triggers the [CNB publishing workflow](.github/workflows/publish-snapshot.yml) independently of the test results. The libraries and BOM on [Glavo/snapshot](https://cnb.cool/Glavo/snapshot) use the first seven characters of the commit SHA as a fixed Maven version.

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

Maintainers must set the `CNB_TOKEN` repository secret to a [CNB access token](https://docs.cnb.cool/en/guide/access-token.html) with package read and write access scoped to `Glavo/snapshot`. The registry must accept Maven release versions. Re-running a commit reuses its version and may fail if the registry disallows overwrites.

## Shrinkable Deployment Profiles

JPMS closure boundaries are enforced by `ModuleShrinkabilityGuardrailsTest`. See [Architecture](docs/architecture.md#23-deployment--shrinkability-profiles) for full details.

| Profile | Core Dependencies | Omitted Heavy Subsystems |
| :--- | :--- | :--- |
| **Minimal Core** | `oruto-app`, `oruto-core`, `oruto-theme`, one renderer | `oruto-widgets*`, `oruto-svg`, unused renderer, `oruto-charts*`, `oruto-3d` |
| **Pure Terminal TUI** | `oruto-core`, `oruto-theme`, `oruto-tui`, `oruto-tui-native` | `oruto-render-cpu`, `oruto-render-gpu`, `oruto-widgets*`, `oruto-svg`, `oruto-3d` |
| **CPU-Only Desktop** | `oruto-app`, optional `oruto-widgets`, `oruto-render-cpu`, `oruto-platform-sdl3` | `oruto-render-gpu`, `oruto-shader`, `oruto-gpu-*`, `oruto-svg`, `oruto-3d` |
| **Wasm / Android Mobile** | `oruto-app-wasm` (or `oruto-app` + `oruto-platform-android`), one renderer, core `oruto-widgets` | Unused renderer, `oruto-svg`, `oruto-widgets-editor`, `oruto-widgets-collection`, `oruto-charts*` |
| **Full Desktop Studio** | Full suite (as in `:examples:gallery`) | None |

The repository also includes focused optional modules that stay outside the core/app closure unless explicitly depended on:

- `oruto-audio`, `oruto-audio-system`, and `oruto-media-ffmpeg` — pure-Java audio output contracts/mixer, optional OS-native FFM audio backends (WASAPI / CoreAudio / PulseAudio-ALSA / AAudio), and `Linker`-free FFmpeg/FFprobe CLI tooling.
- `oruto-widgets-document` — structured rich-text editing, HTML clipboard, pagination, and vector PDF export.
- `oruto-widgets-filechooser` — pure-Java theme-aware `FileChooser` and fallback `FileDialogHost` (`NATIVE_WITH_FALLBACK` / `BUILT_IN`) for DRM/KMS, TUI, and cross-platform consistency.
- `oruto-particles` — 2D particle simulation and batched `TriangleMesh` rendering via `ParticleLayer` and `ParticleSystemController`.
- `oruto-theme-spectrum2`, `oruto-theme-material3`, and `oruto-theme-fluent2` — full Spectrum 2, Material Design 3, and Fluent 2 theme extensions and exclusive components.

## Documentation

- [Architecture & Module Graph](docs/architecture.md)
- [Platform Notes & Capability Matrix](docs/platform-notes.md)
- [Oruto on Android (API 26+)](docs/android.md)
- [Software Rasterizer Performance](docs/software-rasterizer-performance.md)
- [Oruto Gallery Example](examples/gallery/README.md)
- [Oruto Launcher Example](examples/launcher/README.md) with a voxel skin studio, virtual mod library and live diagnostics.
- [Localization (`oruto-i18n`)](modules/oruto-i18n/README.md)
- [Wasm Applications (`oruto-app-wasm`)](modules/oruto-app-wasm/README.md)
- [Font Conformance Suite (`oruto-font-conformance`)](internal/oruto-font-conformance/README.md)
