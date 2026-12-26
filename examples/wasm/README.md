# Oruto in the browser

This experimental example runs a Java button in the browser. The page hosts a canvas. Oruto handles hit testing, state, layout, text shaping and CPU rasterization locally. The deployed application needs only a static HTTP server.

## Build and run

Use JDK 25 for Gradle. Set `GRAALVM_HOME` to an Oracle GraalVM installation with [Web Image](https://www.graalvm.org/latest/reference-manual/web-image/) and install the Native Image build prerequisites. Put Binaryen's `wasm-as` on `PATH`. The reference build uses Oracle GraalVM 25.6.5.1 and Binaryen 134. The paths can also be supplied as `-Poruto.wasm.graalHome=...` and `-Poruto.wasm.binaryenBin=...`.

```sh
./gradlew :examples:wasm:webDist --configuration-cache
jwebserver -p 8000 -d "$PWD/examples/wasm/build/web"
```

Open [localhost:8000](http://localhost:8000/) in a browser supporting WasmGC and WebAssembly exception handling. The button changes color when activated. Keep the launcher, `.js.wasm` module, external TrueType font and font license together when deploying the directory. Serve the module as `application/wasm`.

## Verification

The following opt-in checks require Node.js 24 or later. The browser check also needs Chrome, Chromium or Edge. Set `CHROME_BIN` if the executable is outside the usual locations.

```sh
./gradlew :oruto-wasm-smoke:wasmSmoke :examples:wasm:browserSmoke --configuration-cache
```

The first check validates every pixel of two reference frames on the JVM and in Node.js. The second runs the actual Web Image in a temporary browser profile and checks text, device scale, pointer and keyboard interaction, resizing and teardown through canvas readback. Regular `check` runs the JVM tests without invoking Native Image or a browser.

## Embedding limits

- Set the canvas CSS width and height separately from its physical resolution. Use `tabindex="0"` for keyboard input and `touch-action: none` for direct touch handling.
- Use a single UI thread with inline, single-threaded CPU presentation. Return from `main` after mounting. Close the `WasmCanvas` when replacing it.
- `WasmResources.fetch` loads the font asynchronously. Mount the UI after the font is available so the first frame includes the label.
- The Web Image API is a compile-only dependency. The example initializes the Unicode property table at build time because the browser cannot load the JDK's native ZIP library.
- This path copies damaged pixels to Canvas 2D. Independent popups, IME composition and GPU presentation are outside this example.
