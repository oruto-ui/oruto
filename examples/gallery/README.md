# Oruto Gallery

Launch the desktop gallery with `./gradlew :examples:gallery:runGallery`, or stream it from the JVM to a browser with `./gradlew :examples:gallery:runWebGallery`.

## Independent Composition

Run `./gradlew :examples:gallery:runGallery -Poruto.gallery.dedicatedRenderThread=true` and open **Graphics & Motion**. Hover or press the cards, catch the moving button, and reverse the clip reveal. The counters sample UI commits and presented frames once per second while visible (refreshing the readout itself adds at most one UI commit per second).

Clicking **Block UI Thread (500ms)** intentionally stalls the event loop: when independent presentation is active, the spinner and moving button continue animating throughout the stall. Inline backends—including browser-local Wasm and the default desktop launch—pause with the UI thread.

## Terminal

Open **Hybrid & Platform → Terminal**. On desktop hosts and authenticated loopback JVM Web sessions, the workspace automatically starts the host system shell (ConPTY on Windows, POSIX PTY on macOS/Linux) and closes the process when you leave the room. When a host PTY is unavailable or disabled—including in browser-local Wasm and headless previews—it falls back to the offline `DemoTerminalShell` (try `help`, `progress 75`, `styles`, `chart`, or Ctrl/Cmd-clicking `links`). Switching color palettes preserves scrollback.

Web and mirror listeners default to loopback TCP with token authentication; mirrors in observe mode can view the terminal but cannot send input. Non-loopback listeners, Unix sockets, and unauthenticated Web sessions require `--enable-local-terminal` to expose the host shell. Enable that flag only for trusted clients and keep Gallery and mirror URLs private.

## Browser-Local WebAssembly

GraalVM Web Image compiles the gallery into WasmGC and a JavaScript launcher so input, layout, text shaping, and rendering run entirely in the browser from static files.

### Prerequisites and Build

Requires JDK 25 for Gradle, Oracle GraalVM with [Web Image](https://www.graalvm.org/latest/reference-manual/web-image/) (`GRAALVM_HOME` or `-Poruto.wasm.graalHome=...`), Native Image build tools, and Binaryen's `wasm-as` (`PATH` or `-Poruto.wasm.binaryenBin=...`).

```sh
./gradlew :examples:gallery:webDist --configuration-cache
jwebserver -p 8000 -d "$PWD/examples/gallery/build/web"
```

Open [localhost:8000](http://localhost:8000/) in a desktop browser that supports WasmGC and WebAssembly exception handling. Serve `build/web` over HTTPS or `localhost` with `.js.wasm` as `application/wasm` and JS modules as `text/javascript`.

### Progressive Web App and Feature Parity

`webDist` generates `manifest.webmanifest`, app/maskable icons, and a content-hashed offline Service Worker (`sw.js`) alongside the regular bundle (`GenerateWasmPwaTask`). Using relative `./` paths, the same static directory runs as a standard web page and upgrades to an installable offline PWA over HTTPS or `localhost`.

Desktop and Wasm share all seven rooms (**Overview**, **Controls & Forms**, **Typography & i18n**, **Data & Editing**, **Graphics & Motion**, **Hybrid & Platform**, and **Widget Catalog**), along with responsive navigation (collapsing below 900 px), the Appearance Studio, menus, command palette (`Ctrl+K`), theme/density switcher, and language selector. Desktop-only OS features (separate inspector windows, screen capture, system tray, and **Desktop & Input**) are omitted in Wasm, while file editors/exports use browser pickers and downloads, **WebView & Hybrid** pairs a sandboxed iframe with the OSR demo, and `WasmCanvas` projects a clipped ARIA DOM tree.

### Build Options

- **`-Poruto.wasm.args="..."`**: Space-separated `native-image` flags for `buildWebImage`/`webDist` (explicit `-O` overrides `-Ob`). Falls back to `oruto.native.args`; pass `-Poruto.wasm.args=` to ignore shared flags.
- **`-Poruto.wasm.optimize=true`**: Runs Binaryen `wasm-opt -Oz` (located beside `wasm-as`) and enables `WebAssembly.instantiateStreaming` without recompiling Java. Unoptimized output remains in `build/web-image`.
- **`:examples:gallery:browserStartup`**: Benchmarks decoded Wasm size, navigation-to-first-CPU-frame latency, and JS heap estimate in a fresh browser profile.

### Font Policy

Choose the distribution font policy with `-Poruto.wasm.fontPolicy=<policy>` (default: `SYSTEM_PREFERRED`):

| Policy | Startup and fallback | Shipped fonts |
| :--- | :--- | :--- |
| `SYSTEM_PREFERRED` | Uses an existing local-font grant if available; falls back to bundled fonts otherwise. | Yes |
| `SYSTEM_REQUIRED` | Requires [Local Font Access](https://developer.mozilla.org/en-US/docs/Web/API/Window/queryLocalFonts) and a readable system face; unsupported browsers cannot start the gallery. | No |
| `BUNDLED_ONLY` | Uses bundled fonts without querying local font permission. | Yes |

Fonts load on demand, including [packaged script fallbacks](src/wasm/fonts/README.md). In the font picker, **Access system fonts…** requests permission under `SYSTEM_PREFERRED`, and **Load Font File…** imports a local font under any policy (precedence: manual import > system > bundled). Reload the page after revoking browser font permission to clear cached faces.

## Rendering

Switch backends in the sidebar, **Renderer** menu, or URL query parameter (`#oruto[data-renderer]` reflects the active backend):

| Parameter | Startup order |
| :--- | :--- |
| [`?renderer=auto`](http://localhost:8000/?renderer=auto) *(default)* | WebGPU → WebGL2 → CPU |
| [`?renderer=webgpu`](http://localhost:8000/?renderer=webgpu) | WebGPU → CPU |
| [`?renderer=webgl2`](http://localhost:8000/?renderer=webgl2) | WebGL2 → CPU |
| [`?renderer=cpu`](http://localhost:8000/?renderer=cpu) | Canvas 2D only |

WebGPU requires HTTPS or `localhost`. Each GPU backend loads its renderer and shader bundle on demand (10 s timeout). `auto` falls back to WebGL2 and then CPU on device loss; explicit GPU selections fall back directly to CPU, and WebGL2 automatically retries after context restoration. Application state and keyboard focus persist across switches.

## Verification

Browser smoke tasks require Node.js 24+ and Chrome, Chromium, or Edge (set `CHROME_BIN` if non-standard). Standard `./gradlew check` compiles the Wasm entry point and runs JVM tests without GraalVM or a browser.

```sh
# End-to-end gallery checks (rooms, font policies, accessibility, fallback) + Node.js pixel check
./gradlew :examples:gallery:browserSmoke :oruto-wasm-smoke:wasmSmoke --configuration-cache

# Optional GPU backend checks (1x and 1.5x scale, 3D readback, device loss, live switching)
./gradlew :examples:gallery:browserWebGpuSmoke --configuration-cache
./gradlew :examples:gallery:browserWebGl2Smoke --configuration-cache
./gradlew :examples:gallery:browserGpuSwitchSmoke --configuration-cache
```

Individual probes such as `:examples:gallery:browserAccessibilitySmoke` can also be invoked directly.

## Embedding

To build your own single-canvas Wasm app with `WasmApplication`, `WasmFontCatalog`, and `WasmPresenter`, see the [oruto-app-wasm README](../../modules/oruto-app-wasm/README.md).
