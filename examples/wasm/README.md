# Oruto in the browser

The button and gallery examples run Java in a browser canvas. Oruto handles input, state, layout, text shaping and CPU rasterization locally. Both examples deploy to a static HTTP server.

## Build and run

Use JDK 25 for Gradle. Set `GRAALVM_HOME` to an Oracle GraalVM installation with [Web Image](https://www.graalvm.org/latest/reference-manual/web-image/) and install the Native Image build prerequisites. Put Binaryen's `wasm-as` on `PATH`. The reference build uses Oracle GraalVM 25.6.5.1 and Binaryen 134. The paths can also be supplied as `-Poruto.wasm.graalHome=...` and `-Poruto.wasm.binaryenBin=...`.

```sh
./gradlew :examples:wasm:webDist --configuration-cache
jwebserver -p 8000 -d "$PWD/examples/wasm/build/web"
```

Open [localhost:8000](http://localhost:8000/) in a browser supporting WasmGC and WebAssembly exception handling. The button changes color when activated. Keep the launcher, `.js.wasm` module, external TrueType font and font license together when deploying the directory. Serve the module as `application/wasm`.

## Browser-local gallery

```sh
./gradlew :examples:gallery:webDist --configuration-cache
jwebserver -p 8000 -d "$PWD/examples/gallery/build/web"
```

Open [localhost:8000](http://localhost:8000/) to try Controls, Collections, Charts and Overview. Toggle a form setting, browse the catalog and return to Controls to see the retained state. The sidebar also switches between light and dark themes.

Use a desktop viewport of at least 980 × 600 CSS pixels. This build uses one English-language window and one bundled font. Dialogs stay inside the canvas. The inspector and PDF export require the desktop application. The separate `:examples:gallery:runWebGallery` task runs Oruto on a JVM and streams frames to the browser.

## Verification

The following opt-in checks require Node.js 24 or later. The browser checks also need Chrome, Chromium or Edge. Set `CHROME_BIN` if the executable is outside the usual locations.

```sh
./gradlew :oruto-wasm-smoke:wasmSmoke :examples:wasm:browserSmoke :examples:gallery:browserSmoke --configuration-cache
```

The first check compares two reference frames on the JVM and in Node.js. Both browser checks run the compiled Web Image in a temporary Chromium profile and inspect the rendered pixels. The button check covers font loading failures, text, device scale, pointer and keyboard input, resizing and teardown. The gallery check covers navigation, form state, text entry and theme changes. Regular `check` compiles both entry points and runs the JVM tests without invoking Native Image or a browser.

## Embedding limits

- Set the canvas CSS width and height separately from its physical resolution. Use `tabindex="0"` for keyboard input and `touch-action: none` for direct touch handling.
- Use a single UI thread with inline, single-threaded CPU presentation. Return from `main` after mounting. Close the `WasmCanvas` when replacing it.
- `WasmResources.fetch` loads the font asynchronously. Mount the UI after the font is available so the first frame includes the label.
- The Web Image API is a compile-only dependency. The example initializes the Unicode property table at build time because the browser cannot load the JDK's native ZIP library.
- Direct keyboard input supports one printable Unicode code point per keystroke, including repeats. IME composition and dead keys are unsupported.
- Canvas 2D receives damaged pixels in reusable bands of up to 32,768 pixels. Independent popups and GPU presentation are outside these examples.
