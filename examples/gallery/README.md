# Oruto Gallery

Run the desktop application with `./gradlew :examples:gallery:runGallery`. Use `:examples:gallery:runWebGallery` to stream frames from a JVM to a browser.

## Browser-local WebAssembly

GraalVM Web Image compiles the gallery to WasmGC and a JavaScript launcher. The browser handles input, layout, text shaping and rendering locally. The deployed application needs only a static HTTP server.

Use JDK 25 for Gradle. Set `GRAALVM_HOME` to an Oracle GraalVM installation with [Web Image](https://www.graalvm.org/latest/reference-manual/web-image/) and install the Native Image build prerequisites. Put Binaryen's `wasm-as` on `PATH`. The reference build uses Oracle GraalVM 25.6.5.1 and Binaryen 134. Alternatively, pass `-Poruto.wasm.graalHome=...` and `-Poruto.wasm.binaryenBin=...`.

```sh
./gradlew :examples:gallery:webDist --configuration-cache
jwebserver -p 8000 -d "$PWD/examples/gallery/build/web"
```

Open [localhost:8000](http://localhost:8000/) in a browser with WasmGC and WebAssembly exception handling. Use a viewport of at least 980 × 600 CSS pixels. Deploy the whole `build/web` directory including `webgpu.js`, `oruto-shaders.json`, the TrueType fonts and their licenses. Serve `.js.wasm` as `application/wasm` and JavaScript modules as `text/javascript`.

Desktop and Wasm start on Overview and share the same nine rooms, menus, command palette (Ctrl+K), grouped navigation and status bar. Select a language on Overview or choose **View → Language → Automatic** to follow the browser. Use the header to switch theme and density. Changes to a form or document survive navigation.

The browser starts with [bundled fonts](src/wasm/web/fonts/README.md) covering the translated gallery and built-in samples. Chinese and Japanese share a face and emoji are monochrome. **Load Font File…** accepts local TrueType and OpenType files even without system font access.

On HTTPS or localhost in a browser supporting [Local Font Access](https://developer.mozilla.org/en-US/docs/Web/API/Window/queryLocalFonts), open a font picker and choose **Access system fonts…**. The gallery checks for an existing grant at startup without prompting. If access is unavailable or denied, the bundled fonts remain in use.

The picker lists family names without reading font files for previews. The gallery reads one face per family, preferring a regular style, when the active interface, specimen or editor uses it. Successful reads are shared until the page closes. Revoking permission blocks new reads where the browser reports permission changes. Reload to discard cached faces. Bundled fonts still cover missing glyphs. An unreadable selection leaves the previous family active.

- **Code Editor** opens a user-selected UTF-8 file and saves a snapshot as a download. File drops require the desktop application.
- **Graphics & Motion** includes optical glass, the interactive 3D viewport, SVG Studio, vector controls, rendering benchmarks and motion presets. The image codec demo requires the desktop application.
- **WebView & Hybrid** uses the offscreen demo surface. Native WebViews, separate inspector windows and OS integration such as screen capture and system tray actions require desktop support.
- **Charts** supports depth-tested 3D rendering and a single-page PDF download with embedded font subsets. Browser exports skip stream compression to avoid native zlib.

Text fields accept direct keystrokes and native browser composition. While editing, a temporary DOM input tracks the caret for the IME candidate window. Password fields disable composition and selection sharing.

## Rendering

The gallery requests WebGPU by default. Use HTTPS or localhost for [WebGPU](https://developer.mozilla.org/en-US/docs/Web/API/GPUCanvasContext/configure). Open [the CPU path](http://localhost:8000/?renderer=cpu) to start with Canvas 2D. The renderer selector at the bottom of the sidebar and `document.querySelector("#oruto").dataset.renderer` show the active backend.

WebGPU consumes Oruto scene batches directly on the visible canvas. An unavailable adapter, failed initialization, ten-second startup timeout or lost device switches the session to software rendering. The gallery keeps its current page, form state and keyboard focus on device loss. Choose **WebGPU** or **Software CPU** in the sidebar or the Renderer menu to change backends. Software rendering stays interactive while the browser checks for a new adapter.

## Verification

Use Node.js 24 or newer and Chrome, Chromium or Edge. Set `CHROME_BIN` if the executable is outside the usual locations.

```sh
./gradlew :examples:gallery:browserSmoke :oruto-wasm-smoke:wasmSmoke --configuration-cache
```

The gallery checks run the compiled application in temporary browser profiles. They exercise explicit software rendering and automatic fallback when no adapter is available. They check the Overview landing page, all nine rooms, language and theme changes, the command palette, UTF-8 file transfers, text and composition events, clipboard events, form state, device scale, resizing and teardown. They also exercise missing and malformed fonts and validate a chart download in memory. The local font checks simulate permissions and font data using a bundled file without enumerating fonts on the test machine. The separate renderer check verifies every pixel of two frames on the JVM and in Node.js. Regular `check` compiles the browser entry point and runs JVM tests without requiring GraalVM or a browser.

Run the GPU check separately on a machine with a WebGPU adapter. At 1× and 1.5× scale it checks indexed 3D draws, reads submitted canvas textures, then forces device loss and verifies keyboard focus, navigation and software 3D rendering. It switches the open chart back to WebGPU and checks the first frame after switching to CPU again.

```sh
./gradlew :examples:gallery:browserWebGpuSmoke --configuration-cache
```

## Embedding

- Set CSS dimensions independently of the canvas backing store. Use `tabindex="0"` for keyboard input and `touch-action: none` for direct touch handling.
- Load assets asynchronously with `WasmResources.fetch`. Mount a `WindowHostSession` with inline presentation. Return control to the browser and close the `WasmCanvas` when replacing it.
- Use `WasmLocalFonts.query(false, callback)` to check for an existing grant. Call `WasmLocalFonts.query(true, callback)` directly from a user action to request access. Call `Face.load` only for the faces you need.
- The Web Image API is a compile-only dependency. Initialize the Unicode property table at build time because the browser cannot load the JDK's native ZIP library.
- Include the `webGpuAssets` output of `:oruto-platform-web:generateWebGpuAssets` in the static application directory. Call `WasmCanvas.requestWebGpu` at startup or while presenting software frames. Create a new `GpuRenderer` and swapchain for each supplied device. Release the active device before requesting another. The redraw callback must schedule a new frame after queue saturation or device loss.
- A successful change of context type replaces the canvas element. Reattach external DOM listeners to the new element and repaint the whole scene. A failed retry leaves the software canvas in place. Software frames transfer damaged pixels in bands of up to 32,768 pixels.
