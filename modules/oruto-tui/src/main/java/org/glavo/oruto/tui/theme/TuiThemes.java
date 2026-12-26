package org.glavo.oruto.tui.theme;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.control.Control;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BorderWidth;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.Shadow;
import org.glavo.oruto.text.FontFallbackChain;
import org.glavo.oruto.text.TextAlign;
import org.glavo.oruto.text.TextLayoutConstraints;
import org.glavo.oruto.text.TextLayoutEngine;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.text.TextParagraph;
import org.glavo.oruto.text.TextStyle;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.tui.TerminalCharWidth;
import org.glavo.oruto.tui.TuiMetrics;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.CheckState;
import org.glavo.oruto.widgets.Checkbox;
import org.glavo.oruto.widgets.ProgressBar;
import org.glavo.oruto.widgets.Slider;
import org.glavo.oruto.widgets.Spinner;
import org.glavo.oruto.widgets.ToggleSwitch;
import org.glavo.oruto.widgets.theme.ControlVariant;
import org.glavo.oruto.widgets.theme.Density;
import org.glavo.oruto.widgets.theme.SkinRegistry;
import org.glavo.oruto.widgets.theme.Theme;
import org.glavo.oruto.widgets.theme.ThemeAppearance;
import org.glavo.oruto.widgets.theme.ThemeMetrics;
import org.glavo.oruto.widgets.theme.ThemeMotion;
import org.glavo.oruto.widgets.theme.ThemePalette;
import org.glavo.oruto.widgets.theme.Themes;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Terminal-native lookless themes and {@link SkinRegistry} factories aligned to cell coordinates.
@SuppressWarnings("exports")
@NotNullByDefault
public final class TuiThemes {
    /// Zero-shadow metrics with exact 16px row heights and 8px spacing.
    public static final ThemeMetrics METRICS = new ThemeMetrics(
            TuiMetrics.CELL_WIDTH_PX, 0f, 0f, 0f, 0f,
            BorderWidth.dp(1f), BorderWidth.dp(1f), 1f, 0f,
            Shadow.outer(0, 0, 0, Color.TRANSPARENT),
            Shadow.outer(0, 0, 0, Color.TRANSPARENT),
            Shadow.outer(0, 0, 0, Color.TRANSPARENT),
            TuiMetrics.CELL_HEIGHT_PX, TuiMetrics.CELL_HEIGHT_PX,
            TuiMetrics.CELL_HEIGHT_PX, TuiMetrics.CELL_HEIGHT_PX);

    /// Shared immutable registry installing terminal skins for core interactive controls.
    private static final SkinRegistry SKINS = SkinRegistry.EMPTY
            .with(ActionButton.class, ButtonSkin::new)
            .with(Checkbox.class, CheckboxSkin::new)
            .with(ToggleSwitch.class, ToggleSwitchSkin::new)
            .with(ProgressBar.class, ProgressBarSkin::new)
            .with(Slider.class, SliderSkin::new)
            .with(Spinner.class, SpinnerSkin::new);

    /// Braille spinner frames animated across one cycle when motion is enabled.
    private static final String @Unmodifiable [] SPINNER_FRAMES = {
            "⠋", "⠙", "⠹", "⠸", "⠼", "⠴", "⠦", "⠧", "⠇", "⠏"
    };

    /// Prebuilt dark terminal theme.
    private static final Theme DARK = build(ThemeAppearance.DARK, Themes.dark().palette());
    /// Prebuilt light terminal theme.
    private static final Theme LIGHT = build(ThemeAppearance.LIGHT, Themes.light().palette());
    /// Prebuilt high-contrast terminal theme.
    private static final Theme HIGH_CONTRAST = build(ThemeAppearance.HIGH_CONTRAST, Themes.highContrast().palette());
    /// Reusable per-thread text layout workspace for terminal skins.
    private static final ThreadLocal<TextLayoutEngine> LAYOUT_ENGINE = ThreadLocal.withInitial(TextLayoutEngine::new);

    /// Static factory only.
    private TuiThemes() {}

    /// Dark terminal preset.
    public static Theme dark() { return DARK; }

    /// Light terminal preset.
    public static Theme light() { return LIGHT; }

    /// High-contrast terminal preset.
    public static Theme highContrast() { return HIGH_CONTRAST; }

    /// Builds a theme combining terminal metrics and lookless skins.
    private static Theme build(ThemeAppearance appearance, ThemePalette palette) {
        return new Theme(appearance, palette, Density.COMPACT, METRICS, ThemeMotion.DEFAULT, SKINS);
    }

    /// Computes total terminal column width of a string.
    private static int cellColumns(String text) {
        int cols = 0;
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            cols += TerminalCharWidth.cellWidth(cp);
        }
        return cols;
    }

    /// Draws one line of text aligned to a single terminal row using the inherited font chain.
    private static void drawLine(Control<?, ?> control, Canvas canvas, float x, float y, String text, Color color) {
        @Nullable FontFallbackChain chain = control.environment().containsLocal(TextWidget.FONTS)
                ? control.environment().get(TextWidget.FONTS) : null;
        if (chain == null) return;
        var style = TextStyle.builder(chain, TuiMetrics.CELL_HEIGHT_PX).build();
        var constraints = new TextLayoutConstraints(Float.POSITIVE_INFINITY, WritingMode.HORIZONTAL_TB,
                control.environment().get(Environment.TEXT_DIRECTION), TextAlign.START, 0, 64);
        TextLayoutResult layout = LAYOUT_ENGINE.get()
                .layout(TextParagraph.of(text, style), constraints);
        canvas.drawGlyphRuns(layout.glyphRuns(), x, y, Brush.solid(color));
    }

    /// Checks whether a control is disabled directly or via inherited pseudo-state.
    private static boolean disabled(Control<?, ?> control) {
        return control.isDisabled() || (control.pseudoStateMask() & PseudoState.DISABLED.mask()) != 0;
    }

    /// Renders an {@link ActionButton} as `[ Label ]` with solid highlight on focus/press/hover.
    @NotNullByDefault
    private static final class ButtonSkin implements ControlSkin<ActionButton> {
        @Override
        public LayoutMetrics measure(ActionButton c, LayoutContext cx, BoxConstraints limits) {
            int cols = cellColumns(c.label()) + 4; // "[ " + label + " ]"
            Size size = limits.constrain(new Size(cols * TuiMetrics.CELL_WIDTH_PX, TuiMetrics.CELL_HEIGHT_PX));
            return LayoutMetrics.of(size.width(), size.height());
        }

        @Override
        public void paint(ActionButton c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            var p = c.theme().palette();
            boolean disabled = disabled(c);
            boolean active = !disabled && ((c.pseudoStateMask()
                    & (PseudoState.PRESSED.mask() | PseudoState.HOVERED.mask() | PseudoState.FOCUS_VISIBLE.mask())) != 0);
            Color bg = active
                    ? (c.variant() == ControlVariant.NEGATIVE ? p.negative() : p.accent())
                    : p.surface();
            Color fg = disabled ? p.textDisabled()
                    : active ? (c.variant() == ControlVariant.NEGATIVE ? p.onNegative() : p.onAccent())
                    : p.textPrimary();
            canvas.fillRect(box, Brush.solid(bg));
            drawLine(c, canvas, box.x(), box.y(), "[ " + c.label() + " ]", fg);
        }
    }

    /// Renders a {@link Checkbox} as `[x] Label`, `[ ] Label`, or `[-] Label`.
    @NotNullByDefault
    private static final class CheckboxSkin implements ControlSkin<Checkbox> {
        @Override
        public LayoutMetrics measure(Checkbox c, LayoutContext cx, BoxConstraints limits) {
            int cols = 3 + (c.label().isEmpty() ? 0 : 1 + cellColumns(c.label()));
            Size size = limits.constrain(new Size(cols * TuiMetrics.CELL_WIDTH_PX, TuiMetrics.CELL_HEIGHT_PX));
            return LayoutMetrics.of(size.width(), size.height());
        }

        @Override
        public void paint(Checkbox c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            var p = c.theme().palette();
            boolean disabled = disabled(c);
            boolean focused = !disabled && (c.pseudoStateMask() & PseudoState.FOCUS_VISIBLE.mask()) != 0;
            String glyph = switch (c.state()) {
                case CHECKED -> "[x]";
                case UNCHECKED -> "[ ]";
                case INDETERMINATE -> "[-]";
            };
            String full = c.label().isEmpty() ? glyph : glyph + " " + c.label();
            Color bg = focused ? p.surfaceHover() : p.surface();
            Color fg = disabled ? p.textDisabled()
                    : c.state() == CheckState.UNCHECKED ? p.textPrimary() : p.accent();
            canvas.fillRect(box, Brush.solid(bg));
            drawLine(c, canvas, box.x(), box.y(), full, fg);
        }
    }

    /// Renders a {@link ToggleSwitch} as `[ON ] Label` or `[OFF] Label`.
    @NotNullByDefault
    private static final class ToggleSwitchSkin implements ControlSkin<ToggleSwitch> {
        @Override
        public LayoutMetrics measure(ToggleSwitch c, LayoutContext cx, BoxConstraints limits) {
            int cols = 5 + (c.label().isEmpty() ? 0 : 1 + cellColumns(c.label()));
            Size size = limits.constrain(new Size(cols * TuiMetrics.CELL_WIDTH_PX, TuiMetrics.CELL_HEIGHT_PX));
            return LayoutMetrics.of(size.width(), size.height());
        }

        @Override
        public void paint(ToggleSwitch c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            var p = c.theme().palette();
            boolean disabled = disabled(c);
            boolean focused = !disabled && (c.pseudoStateMask() & PseudoState.FOCUS_VISIBLE.mask()) != 0;
            String prefix = c.checked() ? "[ON ]" : "[OFF]";
            Color indicatorColor = disabled ? p.textDisabled()
                    : c.checked() ? p.positive() : p.textSecondary();
            canvas.fillRect(box, Brush.solid(focused ? p.surfaceHover() : p.surface()));
            drawLine(c, canvas, box.x(), box.y(), prefix, indicatorColor);
            if (!c.label().isEmpty()) {
                drawLine(c, canvas, box.x() + 6 * TuiMetrics.CELL_WIDTH_PX, box.y(),
                        c.label(), disabled ? p.textDisabled() : p.textPrimary());
            }
        }
    }

    /// Renders a {@link ProgressBar} as block characters `███████░░░ 70%`.
    @NotNullByDefault
    private static final class ProgressBarSkin implements ControlSkin<ProgressBar> {
        @Override
        public LayoutMetrics measure(ProgressBar c, LayoutContext cx, BoxConstraints limits) {
            Size size = limits.constrain(new Size(20 * TuiMetrics.CELL_WIDTH_PX, TuiMetrics.CELL_HEIGHT_PX));
            return LayoutMetrics.of(size.width(), size.height());
        }

        @Override
        public void paint(ProgressBar c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            var p = c.theme().palette();
            int totalCols = Math.max(4, Math.round(box.width() / TuiMetrics.CELL_WIDTH_PX));
            int labelCols = c.isIndeterminate() ? 0 : 5; // " 100%"
            int barCols = Math.max(1, totalCols - labelCols);
            var sb = new StringBuilder(totalCols);
            if (c.isIndeterminate()) {
                int pos = Math.round(c.phase() * (barCols - 1));
                for (int i = 0; i < barCols; i++) {
                    sb.append(Math.abs(i - pos) <= 1 ? '█' : '░');
                }
            } else {
                int filled = Math.round(c.value() * barCols);
                for (int i = 0; i < barCols; i++) {
                    sb.append(i < filled ? '█' : '░');
                }
                int pct = Math.round(c.value() * 100f);
                String suffix = String.format(" %3d%%", pct);
                if (barCols + suffix.length() <= totalCols) {
                    sb.append(suffix);
                }
            }
            drawLine(c, canvas, box.x(), box.y(), sb.toString(),
                    disabled(c) ? p.textDisabled() : p.accent());
        }
    }

    /// Renders a {@link Slider} as `───●──────`.
    @NotNullByDefault
    private static final class SliderSkin implements ControlSkin<Slider> {
        @Override
        public LayoutMetrics measure(Slider c, LayoutContext cx, BoxConstraints limits) {
            Size size = limits.constrain(new Size(16 * TuiMetrics.CELL_WIDTH_PX, TuiMetrics.CELL_HEIGHT_PX));
            return LayoutMetrics.of(size.width(), size.height());
        }

        @Override
        public void paint(Slider c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            var p = c.theme().palette();
            int cols = Math.max(3, Math.round(box.width() / TuiMetrics.CELL_WIDTH_PX));
            double min = c.semanticValueMin();
            double max = c.semanticValueMax();
            double t = max > min ? Math.clamp((c.value() - min) / (max - min), 0d, 1d) : 0d;
            int thumb = (int) Math.round(t * (cols - 1));
            var sb = new StringBuilder(cols);
            for (int i = 0; i < cols; i++) {
                sb.append(i == thumb ? '●' : '─');
            }
            Color color = disabled(c) ? p.textDisabled() : p.accent();
            drawLine(c, canvas, box.x(), box.y(), sb.toString(), color);
        }
    }

    /// Renders a {@link Spinner} using Braille frames (static `⠿` when reduced motion is enabled).
    @NotNullByDefault
    private static final class SpinnerSkin implements ControlSkin<Spinner> {
        @Override
        public LayoutMetrics measure(Spinner c, LayoutContext cx, BoxConstraints limits) {
            Size size = limits.constrain(new Size(TuiMetrics.CELL_WIDTH_PX, TuiMetrics.CELL_HEIGHT_PX));
            return LayoutMetrics.of(size.width(), size.height());
        }

        @Override
        public void paint(Spinner c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            var p = c.theme().palette();
            boolean reduced = c.environment().get(Environment.REDUCED_MOTION)
                    || c.theme().motion() == ThemeMotion.REDUCED;
            String glyph = reduced ? "⠿"
                    : SPINNER_FRAMES[Math.floorMod((int) (c.phase() * SPINNER_FRAMES.length), SPINNER_FRAMES.length)];
            drawLine(c, canvas, box.x(), box.y(), glyph,
                    disabled(c) ? p.textDisabled() : p.accent());
        }
    }
}
