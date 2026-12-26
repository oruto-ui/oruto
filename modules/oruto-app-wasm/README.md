# Oruto Wasm applications

Use `org.glavo.oruto.app.wasm` with GraalVM Web Image. Provide a focusable canvas with a stable ID, an accessible label and explicit CSS dimensions. Serve the GPU clients and shader manifests from the asset directory used by `start`. The [Gallery](../../examples/gallery/README.md) packages these assets.

## Starting a single window

The first application font is the startup fallback. Additional sources stay unloaded until requested. This example uses a bundled font and assumes the caller supplies a failure callback.

```java
var catalog = new WasmFontCatalog(WasmFontPolicy.BUNDLED_ONLY, List.of(
        new WasmFontCatalog.Source("Example", "Example-Regular", "fonts/Example-Regular.ttf")));
catalog.loadPrimary(Locale.ENGLISH, "Hello", (family, face) -> {
    var app = new WasmApplication();
    try {
        var fonts = new FontManager(new SystemFontCatalog(List.of(), Map.of()), app.tracker());
        app.onClose(fonts::close);
        fonts.registerFace(family, face);
        var resources = new RenderResources(fonts.composeImageResolver(ImageResourceResolver.EMPTY),
                fonts.outlineResolver(), fonts.colorResolver());
        var chain = fonts.resolveChain(List.of(family), 400, FontSlant.NORMAL, FontSynthesis.ALL, Locale.ENGLISH);
        app.start("oruto", "./", "auto", resources, (session, window, presenter) ->
                session.mount(TextWidget.of("Hello").fontFamily(family),
                        Environment.empty().with(Environment.FONT_MANAGER, fonts).with(TextWidget.FONTS, chain)));
    } catch (RuntimeException | Error failure) {
        app.close();
        throw failure;
    }
}, unavailable);
```

For `SYSTEM_PREFERRED` or `SYSTEM_REQUIRED`, call `catalog.query(false, ...)` before loading the primary face. Use `query(true, ...)` from a user gesture to request access. A required policy ignores application fonts. Handle denial or lack of a usable font before mounting.

Return to the browser after calling `start`. Automatic selection tries WebGPU, WebGL2 and CPU in order. An explicit `webgpu` or `webgl2` request falls back to CPU. Use `presenter.select` to switch without remounting. The canvas element can change when switching context types.

Closing the window, leaving the page or calling `app.close()` cancels pending renderer setup and releases registered resources in reverse order. A page retained in the back-forward cache suspends the window instead.
