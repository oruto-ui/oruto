# Oruto Gallery

Run the desktop application with `./gradlew :examples:gallery:runGallery`, or stream from the JVM to a browser with `./gradlew :examples:gallery:runWebGallery`.

## Independent Composition

Run `./gradlew :examples:gallery:runGallery -Poruto.gallery.dedicatedRenderThread=true` and open **Graphics & Motion**.
Hover or press the cards, catch the moving button, and repeatedly reverse the clip reveal.
The counters sample successful UI commits and presented frames once per second while visible.
Refreshing the readout itself can add one UI commit per second.

**Block UI Thread (500ms)** deliberately stalls the event loop. When the card reports independent presentation,
the spinner and moving button can keep moving throughout the stall. Inline backends, including browser-local
Wasm, pause with the UI. The regular desktop launch keeps its inline scheduling default.

## Terminal

Open **Hybrid & Platform → Terminal**. On desktop hosts and enabled JVM Web sessions, the workspace starts the host system shell (ConPTY on Windows or POSIX PTY on macOS/Linux) automatically and closes the process when you leave the room. When a host PTY is unavailable or disabled (including browser-local Wasm and headless previews), it falls back transparently to the offline `DemoTerminalShell` (try `help`, `progress 75`, `styles`, `chart`, or Ctrl/Cmd-clicking `links`). Switching color palettes preserves scrollback.

The desktop Gallery, JVM Web Gallery and mirrored windows enable the local host shell by default with the standard launch settings. Web and mirror listeners default to loopback TCP with token authentication. A mirror in observe mode can see the terminal but cannot send input.

For a non-loopback listener, a Unix socket or a Web session without token authentication, launching the local host shell requires `--enable-local-terminal`. Only enable it for trusted clients. Anyone with input access can run commands on the host. Keep the Gallery and mirror URLs private.

Browser-local Wasm and headless previews always use the offline demo shell.

## Browser-Local WebAssembly

GraalVM Web Image compiles the gallery into WasmGC and a JavaScript launcher so input, layout, text shaping, and rendering run locally in the browser from a static HTTP server.

### Prerequisites and Build

Use JDK 25 for Gradle, Oracle GraalVM with [Web Image](https://www.graalvm.org/latest/reference-manual/web-image/) (`GRAALVM_HOME` or `-Poruto.wasm.graalHome=...`), Native Image build prerequisites, and Binaryen's `wasm-as` (`PATH` or `-Poruto.wasm.binaryenBin=...`).

```sh
./gradlew :examples:gallery:webDist --configuration-cache
jwebserver -p 8000 -d "$PWD/examples/gallery/build/web"
```

Open [localhost:8000](http://localhost:8000/) in a desktop browser supporting WasmGC and WebAssembly exception handling. Serve `build/web` over HTTPS or localhost with `.js.wasm` as `application/wasm` and JS modules as `text/javascript`.

### Progressive Web App (Offline & Installable)

`webDist` automatically generates `manifest.webmanifest`, multi-size/maskable icons, and a content-hashed offline Service Worker (`sw.js`) alongside the regular static bundle (`GenerateWasmPwaTask`). The same static directory works as an ordinary web page in any browser and upgrades to an installable standalone offline PWA when served over HTTPS or `localhost`, using relative `./` paths so subpath deployments work out of the box.

Desktop and Wasm share the same seven rooms (**Overview**, **Controls & Forms**, **Typography & i18n**, **Data & Editing**, **Graphics & Motion**, **Hybrid & Platform**, and **Widget Catalog**). Both use a responsive wide-rail/compact-drawer layout (collapsing below 900 px physical width), Appearance Studio popover, menus, command palette (`Ctrl+K`), theme/density switcher, and language selector (**View → Language → Automatic (System)** follows the browser).

Desktop-only OS integrations (separate inspector windows, screen capture, system tray, and the **Desktop & Input** tab) are cleanly omitted in Wasm. In the browser, **Data & Editing → Code Editor**, **Graphics & Motion**, and **Data & Editing → Charts** use local file pickers/drag-and-drop and downloads (with uncompressed PDF exports), **Hybrid & Platform → WebView & Hybrid** uses a sandboxed iframe alongside the composited OSR demo, and `WasmCanvas` projects a visually clipped ARIA DOM tree (`aria-owns` / `aria-activedescendant`) for accessibility.

### Build Options

- **`-Poruto.wasm.args="..."`**: Extra `native-image` flags for `buildWebImage`/`webDist` (space-separated; an explicit `-O` level replaces the default `-Ob`). Falls back to `oruto.native.args` when unset; pass `-Poruto.wasm.args=` to ignore shared flags.
- **`-Poruto.wasm.optimize=true`**: Runs Binaryen `wasm-opt -Oz` (must sit beside `wasm-as`) and enables `WebAssembly.instantiateStreaming` on recognized launcher templates without recompiling Java. The unoptimized output stays in `build/web-image`.
- **`:examples:gallery:browserStartup`**: Measures decoded Wasm size, navigation-to-first-CPU-frame time, and JS heap estimate (excluding GPU memory) using bundled fonts in a fresh browser profile.

### Font Policy

Select the distribution font policy with `-Poruto.wasm.fontPolicy=<policy>` (default: `SYSTEM_PREFERRED`):

| Policy | Startup and fallback | Shipped fonts |
| :--- | :--- | :--- |
| `SYSTEM_PREFERRED` | Uses an existing grant when available; falls back to application fonts if unavailable, denied, or no usable face is found. | Yes |
| `SYSTEM_REQUIRED` | Requires [Local Font Access](https://developer.mozilla.org/en-US/docs/Web/API/Window/queryLocalFonts) and a readable system face; unsupported browsers cannot enter the gallery. | No |
| `BUNDLED_ONLY` | Uses application fonts without querying local font permission. | Yes |

Fonts are read on demand, including [packaged script fallbacks](src/wasm/fonts/README.md). In the font picker, **Access system fonts…** requests permission under `SYSTEM_PREFERRED`, and **Load Font File…** imports a local font under all policies (precedence: manual import > system > bundled). Reload to discard cached faces after revoking browser permission.

## Rendering

Switch backends in the sidebar, **Renderer** menu, or URL query parameter (`#oruto[data-renderer]` reflects the active backend):

| Parameter | Startup order |
| :--- | :--- |
| [`?renderer=auto`](http://localhost:8000/?renderer=auto) *(default)* | WebGPU → WebGL2 → CPU |
| [`?renderer=webgpu`](http://localhost:8000/?renderer=webgpu) | WebGPU → CPU |
| [`?renderer=webgl2`](http://localhost:8000/?renderer=webgl2) | WebGL2 → CPU |
| [`?renderer=cpu`](http://localhost:8000/?renderer=cpu) | Canvas 2D only |

WebGPU requires HTTPS or localhost. Each GPU request loads its renderer and shader bundle on demand (10 s timeout). `auto` falls back to WebGL2 and then CPU on device loss; manual selections fall back directly to CPU. WebGL2 context loss falls back to CPU and requests a fresh device upon restoration. State and keyboard focus survive switches and retries.

## Verification

Requires Node.js 24+ and Chrome, Chromium, or Edge (set `CHROME_BIN` if non-standard). Regular `./gradlew check` compiles the Wasm entry point and runs JVM tests without requiring GraalVM or a browser.

```sh
# End-to-end gallery checks (all rooms, font policies, accessibility, fallback) + Node.js pixel check
./gradlew :examples:gallery:browserSmoke :oruto-wasm-smoke:wasmSmoke --configuration-cache

# Optional GPU backend checks (1x and 1.5x scale, 3D readback, device loss, live switching)
./gradlew :examples:gallery:browserWebGpuSmoke --configuration-cache
./gradlew :examples:gallery:browserWebGl2Smoke --configuration-cache
./gradlew :examples:gallery:browserGpuSwitchSmoke --configuration-cache
```

Individual probes such as `:examples:gallery:browserAccessibilitySmoke` can also be run directly.

## Embedding

For building your own single-canvas Wasm application with `WasmApplication`, `WasmFontCatalog`, and `WasmPresenter`, see the [oruto-app-wasm README](../../modules/oruto-app-wasm/README.md).
