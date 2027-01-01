package org.glavo.oruto.widgets;

import java.util.Objects;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.control.RangeSlider;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.theme.SkinRegistry;
import org.glavo.oruto.theme.Theme;
import org.jetbrains.annotations.NotNullByDefault;

/// Default visual skins for controls whose concrete classes live outside {@code oruto-widgets}.
@NotNullByDefault
public final class DefaultWidgetSkins {
    /// Shared immutable registry covering core and multiline editor controls.
    private static final SkinRegistry SKINS = SkinRegistry.EMPTY
            .with(Button.class, DefaultCoreButtonSkin::new)
            .with(RangeSlider.class, DefaultRangeSliderSkin::new)
            .with(TextInput.class, DefaultTextInputSkin::new)
            .withBase(MultilineEditorControl.class, DefaultTextEditorSkin::new);

    /// Static factory namespace only.
    private DefaultWidgetSkins() {}

    /// Returns the shared immutable skin registry for core and multiline editor controls.
    public static SkinRegistry skins() {
        return SKINS;
    }

    /// Applies {@link #skins()} onto {@code base}, keeping its palette, density, metrics, and motion.
    public static Theme apply(Theme base) {
        return Objects.requireNonNull(base, "base").withSkins(SKINS);
    }
}
