package org.glavo.oruto.theme.material3;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.widgets.ComboBox;
import org.glavo.oruto.widgets.PopupChoice;
import org.glavo.oruto.widgets.theme.ThemeAppearance;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.theme.material3.M3Drawing.*;

/// Material Design 3 popup trigger skin reusing `PopupChoice.Skin`'s menu and submenu projection.
@NotNullByDefault
final class M3PopupChoiceSkin<C extends PopupChoice<C>> extends PopupChoice.Skin<C> {
    /// Contact and transition state for this presentation.
    private final M3Feedback feedback = new M3Feedback();

    /// Observes pointer input independently of selection.
    @Override public void onPointer(C c, RoutedEventContext<PointerEvent> cx) {
        feedback.pointer(c, cx);
    }

    /// Releases unfinished transitions on replacement.
    @Override public void uninstall(C c) { feedback.detach(); }

    /// Aligns picker triggers with Material buttons while preserving compact menu-bar items.
    @Override
    public LayoutMetrics measure(C c, LayoutContext cx, BoxConstraints limits) {
        if (c.isMenuBarItem()) return super.measure(c, cx, limits);
        var mode = cx.writingMode();
        float block = Math.clamp(height(c.theme(), c.size()), limits.minBlock(mode), limits.maxBlock(mode));
        return super.measure(c, cx, BoxConstraints.fromLogical(mode, limits.minInline(mode), limits.maxInline(mode),
                block, block));
    }

    /// Renders an MD3 Outlined picker field or a quiet tonal menu-bar trigger with trailing vector chevron.
    @Override
    protected void trigger(C c, Canvas canvas, Rect box) {
        if (box.isEmpty()) return;
        var tokens = tokens(c);
        var colors = tokens.colors();
        boolean disabled = c.isEffectivelyDisabled();
        boolean hover = !disabled && c.hasPseudoState(PseudoState.HOVERED);
        boolean focused = !disabled && c.hasPseudoState(PseudoState.FOCUSED);
        boolean active = !disabled && (c.isOpen() || c.hasPseudoState(PseudoState.PRESSED));
        boolean quiet = c.isMenuBarItem();

        float radius = quiet ? tokens.shapes().small() : tokens.shapes().extraSmall();
        var shape = rounded(box, radius);
        if (!quiet) {
            canvas.fillRoundedRect(shape, Brush.solid(colors.surface()));
            float strokeW = active || focused ? 2f : 1f;
            var edge = disabled ? withAlpha(colors.onSurface(), 0.12f)
                    : active || focused ? colors.primary()
                    : hover ? colors.onSurface() : colors.outline();
            border(canvas, box, radius, strokeW, edge);
        }
        if (!disabled) {
            feedback.paint(c, canvas, box, shape, colors.onSurface(), hover, focused, active, null);
        }

        String caption = c.displayLabel();
        var ink = disabled ? withAlpha(colors.onSurface(), 0.38f)
                : caption.isEmpty() ? colors.onSurfaceVariant() : colors.onSurface();
        @Nullable var title = label(c, caption.isEmpty() ? c.placeholder() : caption, c.size(), 400);
        if (quiet) {
            canvas.withClip(box, clip -> centered(clip, box, title, ink));
        } else {
            float span = length(c, box);
            var body = slot(c, box, 12f, Math.max(0f, span - 40f), thickness(c, box));
            if (!body.isEmpty()) {
                canvas.withClip(body, clip -> text(c, clip, body, 0f, title, ink));
            }
            var arrowBox = slot(c, box, span - 26f, 16f, 16f);
            canvas.withClip(box, clip -> {
                if (c.isOpen()) {
                    drawChevronUp(clip, arrowBox, ink, 1.8f);
                } else {
                    drawChevronDown(clip, arrowBox, ink, 1.8f);
                }
            });
        }
        focusRing(c, canvas, box, box, radius, null, tokens);
    }

    /// Keeps row clipping aligned with the four-unit menu corners.
    @Override protected RoundedRect panelShape(C c, Rect panel) {
        return rounded(panel, tokens(c).shapes().extraSmall());
    }

    /// Elevated tonal menu surface.
    @Override protected void paintPanelBackground(C c, Canvas canvas, Rect panel) {
        var colors = tokens(c).colors();
        var shape = panelShape(c, panel);
        Material3Elevation.drawElevation(canvas, shape, colors, 2, 1f);
        canvas.fillRoundedRect(shape, Brush.solid(colors.surfaceContainer()));
    }

    /// Retains an explicit outline in high contrast.
    @Override protected void paintPanelBorder(C c, Canvas canvas, RoundedRect shape, float scale) {
        if (c.theme().appearance() == ThemeAppearance.HIGH_CONTRAST) {
            canvas.strokeRoundedRect(shape, 1f, Brush.solid(tokens(c).colors().outline()));
        }
    }

    /// Keeps accepted selection distinct from the moving keyboard or pointer highlight.
    @Override protected void paintRowBackground(C c, Canvas canvas, Rect row, int itemIndex,
                                                 boolean active, boolean selected, boolean disabled) {
        var tokens = tokens(c);
        var colors = tokens.colors();
        if (selected && c instanceof ComboBox<?>) canvas.fillRect(row, Brush.solid(colors.secondaryContainer()));
        float alpha = feedback.spring(itemIndex).animateTo(c, active && !disabled ? M3StateLayer.FOCUS_ALPHA : 0f,
                tokens.motion().fastEffects());
        if (alpha > 0f) canvas.fillRect(row, Brush.solid(withAlpha(colors.onSurface(), alpha)));
    }
}
