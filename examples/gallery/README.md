# Oruto Gallery

Run the desktop application with `./gradlew :examples:gallery:runGallery`. Use `:examples:gallery:runWebGallery` to stream frames from a JVM to a browser.

## Browser-local WebAssembly

GraalVM Web Image compiles the gallery to WasmGC and a JavaScript launcher. The browser handles input, layout, text shaping and rendering locally. The deployed application needs only a static HTTP server.

Use JDK 25 for Gradle. Set `GRAALVM_HOME` to an Oracle GraalVM installation with [Web Image](https://www.graalvm.org/latest/reference-manual/web-image/) and install the Native Image build prerequisites. Put Binaryen's `wasm-as` on `PATH`. The reference build uses Oracle GraalVM 25.6.5.1 and Binaryen 134. Alternatively, pass `-Poruto.wasm.graalHome=...` and `-Poruto.wasm.binaryenBin=...`.

```sh
./gradlew :examples:gallery:webDist --configuration-cache
jwebserver -p 8000 -d "$PWD/examples/gallery/build/web"
```

Open [localhost:8000](http://localhost:8000/) in a browser with WasmGC and WebAssembly exception handling. Use a viewport of at least 980 × 600 CSS pixels. Deploy the whole `build/web` directory including `webgpu.js`, `oruto-shaders.json`, the TrueType font and its license. Serve `.js.wasm` as `application/wasm` and JavaScript modules as `text/javascript`.

Try Controls, Collections, Charts, Graphics & Motion and Overview. Drag a curve handle or the glass lens and compare motion presets. Toggle a form setting, browse the catalog and return to Controls to see the retained state. The sidebar switches between light and dark themes.

The browser gallery uses one English-language window and one bundled font. Dialogs stay on the canvas. The 3D Scientific tab uses a depth-tested GPU pass or a software Z-buffer. Use the export button on a chart to download a single-page PDF with embedded font subsets. The browser export skips stream compression to avoid native zlib. The inspector requires the desktop application. Text fields accept direct keystrokes and native browser composition. While editing, a temporary DOM input tracks the caret for the IME candidate window. Password fields disable composition and selection sharing.

## Rendering

The gallery requests WebGPU by default. Use HTTPS or localhost for [WebGPU](https://developer.mozilla.org/en-US/docs/Web/API/GPUCanvasContext/configure). Open [the CPU path](http://localhost:8000/?renderer=cpu) to start with Canvas 2D. The badge at the bottom of the sidebar and `document.querySelector("#oruto").dataset.renderer` show the active backend.

WebGPU consumes Oruto scene batches directly on the visible canvas. An unavailable adapter, failed initialization, ten-second startup timeout or lost device switches the session to software rendering. The gallery keeps its current page, form state and keyboard focus on device loss. Select **Use WebGPU** to request a new device or **Use CPU** to switch back. Software rendering stays interactive while the browser checks for a new adapter.

## Verification

Use Node.js 24 or newer and Chrome, Chromium or Edge. Set `CHROME_BIN` if the executable is outside the usual locations.

```sh
./gradlew :examples:gallery:browserSmoke :oruto-wasm-smoke:wasmSmoke --configuration-cache
```

The gallery checks run the compiled application in temporary browser profiles. They exercise explicit software rendering and automatic fallback when no adapter is available. They check navigation, theme changes, text and composition events, clipboard events, form state, device scale, resizing and teardown. They also exercise missing and malformed fonts and validate a chart download in memory. The separate renderer check verifies every pixel of two frames on the JVM and in Node.js. Regular `check` compiles the browser entry point and runs JVM tests without requiring GraalVM or a browser.

Run the GPU check separately on a machine with a WebGPU adapter. At 1× and 1.5× scale it checks indexed 3D draws, reads submitted canvas textures, then forces device loss and verifies keyboard focus, navigation and software 3D rendering. It switches the open chart back to WebGPU and checks the first frame after switching to CPU again.

```sh
./gradlew :examples:gallery:browserWebGpuSmoke --configuration-cache
```

## Embedding

- Set CSS dimensions independently of the canvas backing store. Use `tabindex="0"` for keyboard input and `touch-action: none` for direct touch handling.
- Load assets asynchronously with `WasmResources.fetch`. Mount a `WindowHostSession` with inline presentation. Return control to the browser and close the `WasmCanvas` when replacing it.
- The Web Image API is a compile-only dependency. Initialize the Unicode property table at build time because the browser cannot load the JDK's native ZIP library.
- Include the `webGpuAssets` output of `:oruto-platform-web:generateWebGpuAssets` in the static application directory. Call `WasmCanvas.requestWebGpu` at startup or while presenting software frames. Create a new `GpuRenderer` and swapchain for each supplied device. Release the active device before requesting another. The redraw callback must schedule a new frame after queue saturation or device loss.
- A successful change of context type replaces the canvas element. Reattach external DOM listeners to the new element and repaint the whole scene. A failed retry leaves the software canvas in place. Software frames transfer damaged pixels in bands of up to 32,768 pixels.
