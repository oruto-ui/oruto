package org.glavo.oruto.example.wasm;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.core.UiRuntime;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.SurfacePresenter;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.scene.OutlineAdapter;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.font.FontFace;
import org.glavo.oruto.platform.wasm.WasmCanvas;
import org.glavo.oruto.platform.wasm.WasmResources;
import org.glavo.oruto.render.cpu.CpuSurfacePresenter;
import org.glavo.oruto.render.cpu.ImageResourceResolver;
import org.glavo.oruto.render.cpu.RenderResources;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.spi.resource.ResourceKey;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.text.FontEntry;
import org.glavo.oruto.text.FontFallbackChain;
import org.jetbrains.annotations.NotNullByDefault;

import java.lang.foreign.MemorySegment;

/// An Oruto button whose state, input, layout and pixels live in the browser.
@NotNullByDefault
public final class WasmDemo {
    /// No instances.
    private WasmDemo() {}

    /// Loads the font from the static deployment without blocking the page.
    public static void main(String[] args) {
        WasmResources.fetch("NotoSansMongolian-Regular.ttf", WasmDemo::mount, System.err::println);
    }

    /// Mounts the button once the browser has delivered the font.
    private static void mount(byte[] fontBytes) {
        var face = FontFace.parse(MemorySegment.ofArray(fontBytes));
        var id = new FontResourceId(1);
        var tracker = new ResourceLifecycleTracker();
        tracker.registerBorrowed(ResourceKey.of(id), () -> {});
        var resources = new RenderResources(ImageResourceResolver.EMPTY, (font, glyph, size, sink) ->
                id.equals(font) && face.emitOutline(glyph, size, true, new OutlineAdapter(sink)));
        var canvas = WasmCanvas.open("oruto");
        var presenter = SurfacePresenter.cpu(new CpuSurfacePresenter(resources, 1));
        var session = new WindowHostSession(canvas.host(), canvas.window(), new UiRuntime(),
                presenter, tracker, RenderThreadingMode.INLINE);
        var warm = Signal.of(false);
        var button = Button.of("Switch color", () -> warm.set(!warm.get()))
                .fonts(FontFallbackChain.of(new FontEntry(id, face)))
                .style(s -> s.fontSize(18).foreground(Color.WHITE)
                        .bind(StyleKey.BACKGROUND, () -> Brush.solid(warm.get()
                                ? Color.srgb(0.78f, 0.29f, 0.07f) : Color.srgb(0.15f, 0.32f, 0.79f))));
        session.setBackgroundColor(Color.TRANSPARENT);
        session.mount(button);
        session.runtime().focusManager().focusInitial(button, FocusOrigin.PROGRAMMATIC);
    }
}
