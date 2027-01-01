# Oruto Wasm Applications

Use `org.glavo.oruto.app.wasm` with GraalVM Web Image to mount a single-canvas Oruto window in the browser.

## Canvas and Build Requirements

- Provide a focusable `<canvas>` with a stable ID, accessible label, explicit CSS dimensions independent of its backing store, `tabindex="0"`, and `touch-action: none`.
- Serve the `webGpuAssets` output of `:oruto-platform-web:generateWebGpuAssets` from the `assetBase` directory passed to `start` (see [Gallery](../../examples/gallery/README.md) for a complete build).
- Keep the Web Image API as a `compileOnly` dependency and initialize Unicode/font tables at build time (`--initialize-at-build-time=org.glavo.oruto.text.unicode,org.glavo.oruto.font.TableTag`), since the browser cannot load the JDK's native ZIP library.

## Starting a Single Window

The first application font is the startup fallback; additional sources remain unloaded until requested. Load other binary assets asynchronously with `WasmResources.fetch`.

```java
var catalog = new WasmFontCatalog(WasmFontPolicy.BUNDLED_ONLY, List.of(
        new WasmFontCatalog.Source("Example", "Example-Regular", "fonts/Example-Regular.ttf")));
catalog.loadPrimary(Locale.ENGLISH, "Hello", (family, face) -> {
    var app = new WasmApplication();
    try {
        var fonts = app.createFontManager(new SystemFontCatalog(List.of(), Map.of()));
        fonts.registerFace(family, face);
        var resources = new RenderResources(fonts.composeImageResolver(ImageResourceResolver.EMPTY),
                fonts.outlineResolver(), fonts.colorResolver());
        var chain = fonts.resolveChain(List.of(family), 400, FontSlant.NORMAL, FontSynthesis.ALL, Locale.ENGLISH);
        app.start("oruto", "./", "auto", resources, (session, window, presenter) ->
                session.mount(Text.of("Hello").fontFamily(family).materialize(),
                        Environment.empty().with(Environment.FONT_MANAGER, fonts).with(TextWidget.FONTS, chain)));
    } catch (RuntimeException | Error failure) {
        app.close();
        throw failure;
    }
}, unavailable);
```

- **Local fonts**: For `SYSTEM_PREFERRED` or `SYSTEM_REQUIRED`, call `catalog.query(false, ...)` to check an existing grant before loading the primary face, and `catalog.query(true, ...)` from a user gesture to request permission. `SYSTEM_REQUIRED` ignores application fonts; handle denial or missing faces before mounting.
- **Renderer lifecycle**: Return to the browser after calling `start`. `"auto"` tries WebGPU, WebGL2, and CPU in order; `"webgpu"` or `"webgl2"` falls back to CPU. Call `presenter.select(...)` to switch backends without remounting—note that changing context types replaces the `<canvas>` DOM element, so reattach any external DOM listeners.
- **Progressive Web App (PWA)**: Any standard static Wasm build can support installable offline PWA mode without producing a separate bundle by shipping a relative-path `manifest.webmanifest`, app icons (`192x192`, `512x512`, and `maskable`), and a content-hashed `sw.js` (as done by `GenerateWasmPwaTask` in [Gallery](../../examples/gallery/README.md)). Query `WasmPWACapability` from `PlatformHost.queryCapability(WasmPWACapability.class)` to observe display mode (`BROWSER` / `STANDALONE` / `MINIMAL_UI` / `FULLSCREEN`), install readiness, and prompt triggers.
- **Teardown**: Closing the window, leaving the page, or calling `app.close()` cancels pending renderer negotiation and runs `onClose` hooks in reverse order. Pages retained in the back-forward cache suspend instead.
