# Oruto Gallery

Run the desktop application with `./gradlew :examples:gallery:runGallery`. Use `:examples:gallery:runWebGallery` to stream frames from a JVM to a browser.

## Browser-local WebAssembly

GraalVM Web Image compiles the gallery to WasmGC and a JavaScript launcher. The browser handles input, layout, text shaping and rendering locally. The deployed application needs only a static HTTP server.

Use JDK 25 for Gradle. Set `GRAALVM_HOME` to an Oracle GraalVM installation with [Web Image](https://www.graalvm.org/latest/reference-manual/web-image/) and install the Native Image build prerequisites. Put Binaryen's `wasm-as` on `PATH`. The reference build uses Oracle GraalVM 25.6.5.1 and Binaryen 134. Alternatively, pass `-Poruto.wasm.graalHome=...` and `-Poruto.wasm.binaryenBin=...`.

```sh
./gradlew :examples:gallery:webDist --configuration-cache
jwebserver -p 8000 -d "$PWD/examples/gallery/build/web"
```

Open [localhost:8000](http://localhost:8000/) in a desktop browser with WasmGC and WebAssembly exception handling. Use a viewport of at least 980 × 600 CSS pixels. Serve the whole `build/web` directory over HTTPS or localhost. Serve `.js.wasm` as `application/wasm` and JavaScript modules as `text/javascript`.

Desktop and Wasm start on Overview and share the same nine rooms, menus, command palette (Ctrl+K), grouped navigation and status bar. Select a language on Overview or choose **View → Language → Automatic** to follow the browser. Use the header to switch theme and density. Changes to a form or document survive navigation.

### Web Image options

Pass extra `native-image` flags to `buildWebImage` or `webDist` with `oruto.wasm.args`. Separate flags with spaces and quote values containing spaces. An explicit optimization level replaces the default `-Ob`.

```sh
./gradlew :examples:gallery:webDist "-Poruto.wasm.args=-O3" --configuration-cache
```

When `oruto.wasm.args` is absent, Web Image uses `oruto.native.args`. Set `-Poruto.wasm.args=` to ignore shared flags. The gallery's required module and initialization options remain in effect.

Use `-Poruto.wasm.optimize=true` to run Binaryen's `wasm-opt -Oz` when assembling distributions. Put it beside `wasm-as`. For the recognized GraalVM 25.6 browser launcher, this option also streams compilation when the response is served as `application/wasm`. Other launcher templates keep their original loader. The original Web Image remains in `build/web-image`. Changing this flag alone does not recompile Java or rerun Native Image.

Run `:examples:gallery:browserStartup` with the same build flags to measure the decoded Wasm size, navigation time through the first CPU frame and the browser's JavaScript heap estimate. The probe uses bundled fonts, a fresh browser profile and a local server. Compare several runs at the same viewport. The heap estimate excludes GPU allocations and does not measure total process memory.

### Font policy

`SYSTEM_PREFERRED` is the default. The Gradle property `oruto.wasm.fontPolicy` selects the policy for `webDist`. This command builds a distribution that never queries system fonts.

```sh
./gradlew :examples:gallery:webDist "-Poruto.wasm.fontPolicy=BUNDLED_ONLY" --configuration-cache
```

| Policy | Startup and fallback | Shipped fonts |
| --- | --- | --- |
| `SYSTEM_PREFERRED` | Uses an existing grant when available. Starts with application fonts if access is unavailable, denied or no usable system face is found. | Yes |
| `SYSTEM_REQUIRED` | Requires [Local Font Access](https://developer.mozilla.org/en-US/docs/Web/API/Window/queryLocalFonts) and a readable system face. A denied request can be retried on the startup page. Unsupported browsers cannot enter the gallery. | No |
| `BUNDLED_ONLY` | Uses application fonts without checking or requesting local font permission. | Yes |

Open a font picker to select a family for the interface, specimen or editor. With the default policy, choose **Access system fonts…** in the picker on a supported browser to enable system fonts after startup. **Load Font File…** accepts an explicitly selected file under all three policies. A manual import takes priority over a system family of the same name, followed by the packaged version.

Files are read on demand, including [packaged script fallbacks](src/wasm/fonts/README.md). Browsing the list does not read every font. Revoking system permission blocks new reads where the browser reports permission changes. Reload to discard cached faces.

### Gallery features

- **Code Editor** opens a UTF-8 file from the picker or a drop onto the canvas and saves a snapshot as a download. A pending read never overwrites intervening edits.
- **Graphics & Motion** includes optical glass, the interactive 3D viewport, SVG Studio, vector controls, rendering benchmarks and motion presets. Image Codecs displays the same artwork through the browser PNG codec and the Java QOI codec on CPU, WebGPU and WebGL2. Open a local PNG, JPEG or WebP file up to 8 MiB and 4,194,304 pixels. Drop an image or paste it onto the Graphics canvas to replace the preview. The file stays in the browser. Export PDF downloads the full image at 96 DPI, independent of the preview fit.
- **WebView & Hybrid** opens an interactive Markdown preview in a sandboxed iframe on both Web and Wasm. Edit the document or toggle a preview task to update the other pane. Switch to **Offscreen OSR** for the composited demo. On Wasm, code block copies use the browser text clipboard. If permission is denied, application paste commands fall back to the latest local copy. Focused text fields retain native browser shortcuts.
- Separate inspector windows and OS integration such as screen capture and system tray actions require desktop support.
- **Charts** supports depth-tested 3D rendering and a single-page PDF download with embedded font subsets. Browser exports skip stream compression to avoid native zlib.

Text fields accept direct keystrokes and native browser composition. While editing, a temporary DOM input tracks the caret for the IME candidate window. Password fields disable composition and selection sharing.

## Rendering

Choose a renderer in the sidebar, in the Renderer menu or with a URL parameter. The selector and `document.querySelector("#oruto").dataset.renderer` show the active backend.

| Parameter | Startup order |
| --- | --- |
| [`?renderer=auto`](http://localhost:8000/?renderer=auto) (default) | WebGPU → WebGL2 → CPU |
| [`?renderer=webgpu`](http://localhost:8000/?renderer=webgpu) | WebGPU → CPU |
| [`?renderer=webgl2`](http://localhost:8000/?renderer=webgl2) | WebGL2 → CPU |
| [`?renderer=cpu`](http://localhost:8000/?renderer=cpu) | Canvas 2D only |

Use HTTPS or localhost for [WebGPU](https://developer.mozilla.org/en-US/docs/Web/API/GPUCanvasContext/configure). Each GPU request loads its own renderer and shader bundle on demand and times out after ten seconds. Automatic mode also tries WebGL2 after WebGPU device loss. A manual selection tries only the chosen backend before falling back to software. The gallery remains interactive during retries and keeps the current page, form state and keyboard focus. After WebGL2 context loss, it draws software frames and requests a fresh device on restoration unless another renderer was selected.

## Verification

Use Node.js 24 or newer and Chrome, Chromium or Edge. Set `CHROME_BIN` if the executable is outside the usual locations.

```sh
./gradlew :examples:gallery:browserSmoke :oruto-wasm-smoke:wasmSmoke --configuration-cache
```

The gallery checks run the compiled application in temporary browser profiles. They exercise explicit software rendering and automatic fallback when no adapter is available. They check the Overview landing page, all nine rooms, language and theme changes, the command palette, UTF-8 file transfers and editor drops, text and composition events, clipboard events, form state, device scale, resizing and teardown. They also validate a chart download in memory. The font checks run all three policies against separate distributions. They simulate permission changes, missing or malformed faces, manual imports and lazy reads without enumerating host fonts. The separate renderer check verifies every pixel of two frames on the JVM and in Node.js. Regular `check` compiles the browser entry point and runs JVM tests without requiring GraalVM or a browser.

Run the GPU checks separately on machines supporting the corresponding APIs. Each backend is tested at 1× and 1.5× scale with canvas readbacks, indexed 3D draws and forced device loss. The switching check requires both APIs and verifies live fallback, iframe continuity and shader failure recovery.

```sh
./gradlew :examples:gallery:browserWebGpuSmoke --configuration-cache
./gradlew :examples:gallery:browserWebGl2Smoke --configuration-cache
./gradlew :examples:gallery:browserGpuSwitchSmoke --configuration-cache
```

### Browser accessibility

`WasmCanvas` exposes the window's semantic tree as a visually clipped DOM subtree. The canvas owns its root through `aria-owns` and reports logical focus through `aria-activedescendant`. Controls forward focus, activation and value changes to the Oruto accessibility bridge. Password and sensitive values are withheld. Only realized virtual items are published.

Run `:examples:gallery:browserAccessibilitySmoke` to check live DOM updates, actions and teardown. This probe also runs with `browserSmoke`.

## Embedding

- Set CSS dimensions independently of the canvas backing store. Use `tabindex="0"` for keyboard input and `touch-action: none` for direct touch handling.
- Use [WasmApplication](../../modules/oruto-app-wasm/README.md) for a single canvas with renderer selection and resource cleanup. Load additional assets asynchronously with `WasmResources.fetch`.
- Use `WasmLocalFonts.query(false, callback)` to check for an existing grant. Call `WasmLocalFonts.query(true, callback)` directly from a user action to request access. Call `Face.load` only for the faces you need.
- The Web Image API is a compile-only dependency. Initialize the Unicode property table at build time because the browser cannot load the JDK's native ZIP library.
- Include the `webGpuAssets` output of `:oruto-platform-web:generateWebGpuAssets` in the static application directory. Call `WasmCanvas.requestWebGpu` or `WasmCanvas.requestWebGl2` at startup or while presenting software frames. Create a new `GpuRenderer` and swapchain for each supplied device. Release the active device before requesting another. The redraw callback must schedule a new frame after queue saturation or device loss.
- A successful change of context type replaces the canvas element. Reattach external DOM listeners to the new element and repaint the whole scene. A failed retry leaves the software canvas in place. Software frames transfer damaged pixels in bands of up to 32,768 pixels.
