package org.glavo.oruto.example.wasm;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.text.FontFallbackChain;
import org.jetbrains.annotations.NotNullByDefault;

/// An Oruto button whose state, input, layout and pixels live in the browser.
@NotNullByDefault
public final class WasmDemo {
    /// No instances.
    private WasmDemo() {}

    /// Loads the font from the static deployment without blocking the page.
    public static void main(String[] args) {
        WasmLauncher.launch(WasmDemo::mount);
    }

    /// Mounts the button once the browser has delivered the font.
    private static void mount(WindowHostSession session, FontFallbackChain fonts) {
        var warm = Signal.of(false);
        var button = Button.of("Switch color", () -> warm.set(!warm.get()))
                .fonts(fonts)
                .style(s -> s.fontSize(18).foreground(Color.WHITE)
                        .bind(StyleKey.BACKGROUND, () -> Brush.solid(warm.get()
                                ? Color.srgb(0.78f, 0.29f, 0.07f) : Color.srgb(0.15f, 0.32f, 0.79f))));
        session.setBackgroundColor(Color.TRANSPARENT);
        session.mount(button);
        session.runtime().focusManager().focusInitial(button, FocusOrigin.PROGRAMMATIC);
    }
}
