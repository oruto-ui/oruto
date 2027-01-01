# Oruto

**Oruto** (`org.glavo.oruto`) is a pure-Java, cross-platform, low-footprint UI framework built on **Java 25** and **JPMS**.

## Design Pillars

- **Pure-Java Engine, Zero Bundled Native Binaries**: Font parsing, shaping and layout, pure-Java image codec plugins, 2D/3D software rasterization, shader IR compilation, and reactive UI state are pure Java. Native platform and GPU backends bind system libraries directly via Java 25 FFM and never bundle `.dll`, `.so`, or `.dylib` binaries.
- **Zero Runtime Reflection & AOT-Ready**: Standard `ServiceLoader` discovery with constant `Class` literals and canonical GraalVM `reachability-metadata.json` keep Oruto compatible with GraalVM 25 `native-image` (Tier 2 AOT) and `jlink`.
- **Zero `java.desktop` in Core & SPI**: Core modules depend only on `java.base` (Swing embedding is isolated in the optional `oruto-platform-swing` bridge), enforced automatically by `:oruto-arch-checks`.
- **Zero Idle Cost & Deep Hibernation**: Zero periodic wakeups when idle or occluded; `HIBERNATED` releases swapchains, atlases, and GPU devices down to **0 B** framework VRAM.
- **Fine-Grained Unboxed Reactivity & Declarative UI**: Immutable Flutter-style short-named widgets (`Flex`, `Box`, `Text`, `ActionButton`, `Dialog`, `ButtonMatrix`, ...) pair with unboxed `Signal`s, transactional controllers, and retained `*Widget` nodes with zero monolithic `*UI` facades.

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
./gradlew :examples:tui-demo:runTuiDemo
./gradlew :examples:android-demo:run
./gradlew :examples:benchmark:run
```

## Shrinkable Deployment Profiles

JPMS closure boundaries are enforced by `ModuleShrinkabilityGuardrailsTest`. See [Architecture](docs/architecture.md#23-deployment--shrinkability-profiles) for full details.

| Profile | Core Dependencies | Omitted Heavy Subsystems |
| :--- | :--- | :--- |
| **Minimal Core** | `oruto-app`, `oruto-core`, `oruto-theme`, one renderer | `oruto-widgets*`, `oruto-svg`, unused renderer, `oruto-charts*`, `oruto-3d` |
| **Pure Terminal TUI** | `oruto-core`, `oruto-theme`, `oruto-tui`, `oruto-tui-native` | `oruto-render-cpu`, `oruto-render-gpu`, `oruto-widgets*`, `oruto-svg`, `oruto-3d` |
| **CPU-Only Desktop** | `oruto-app`, optional `oruto-widgets`, `oruto-render-cpu`, `oruto-platform-sdl3` | `oruto-render-gpu`, `oruto-shader`, `oruto-gpu-*`, `oruto-svg`, `oruto-3d` |
| **Wasm / Android Mobile** | `oruto-app-wasm` (or `oruto-app` + `oruto-platform-android`), one renderer, core `oruto-widgets` | Unused renderer, `oruto-svg`, `oruto-widgets-editor`, `oruto-widgets-collection`, `oruto-charts*` |
| **Full Desktop Studio** | Full suite (as in `:examples:gallery`) | None |

The gallery also demonstrates two optional modules. `oruto-widgets-document` adds structured rich-text editing, pagination and PDF export. `oruto-particles` adds 2D particle effects through `ParticleLayer` and `ParticleSystemController`.

## Documentation

- [Architecture & Module Graph](docs/architecture.md)
- [Platform Notes & Capability Matrix](docs/platform-notes.md)
- [Oruto on Android (API 26+)](docs/android.md)
- [Software Rasterizer Performance](docs/software-rasterizer-performance.md)
- [Oruto Gallery Example](examples/gallery/README.md)
- [Localization (`oruto-i18n`)](modules/oruto-i18n/README.md)
- [Wasm Applications (`oruto-app-wasm`)](modules/oruto-app-wasm/README.md)
- [Font Conformance Suite (`oruto-font-conformance`)](internal/oruto-font-conformance/README.md)
