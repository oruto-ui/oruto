package org.glavo.oruto.theme.material3;

import org.glavo.oruto.base.color.Color;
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
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.widgets.PopupChoice;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.glavo.oruto.theme.ThemeAppearance;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import static org.glavo.oruto.theme.ThemeContrast.withAlpha;
import static org.glavo.oruto.theme.material3.M3Drawing.*;
import static org.glavo.oruto.widgets.SkinDrawing.border;
import static org.glavo.oruto.widgets.SkinDrawing.centered;
import static org.glavo.oruto.widgets.SkinDrawing.length;
import static org.glavo.oruto.widgets.SkinDrawing.rounded;
import static org.glavo.oruto.widgets.SkinDrawing.slot;
import static org.glavo.oruto.widgets.SkinDrawing.text;
import static org.glavo.oruto.widgets.SkinDrawing.thickness;

/// Material Design 3 popup trigger skin reusing `PopupChoice.Skin`'s menu and submenu projection.
@NotNullByDefault
final class M3PopupChoiceSkin<C extends PopupChoice<C>> extends PopupChoice.Skin<C> {
    /// Contact and transition state for this presentation.
    private final M3Feedback feedback = new M3Feedback();

    /// Observes pointer ripples only for menu-bar items (outlined pickers never ripple).
    @Override public void onPointer(C c, RoutedEventContext<PointerEvent> cx) {
        if (c.isMenuBarItem()) feedback.pointer(c, cx);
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

    /// Renders a transparent MD3 Outlined picker field or a quiet menu-bar trigger with trailing chevron.
    @Override
    protected void trigger(C c, Canvas canvas, Rect box) {
        if (box.isEmpty()) return;
        var tokens = tokens(c);
        var colors = tokens.colors();
        boolean disabled = c.isEffectivelyDisabled();
        boolean hover = !disabled && c.hasPseudoState(PseudoState.HOVERED);
        boolean focused = !disabled && c.hasPseudoState(PseudoState.FOCUS_VISIBLE);
        boolean active = !disabled && (c.isOpen() || c.hasPseudoState(PseudoState.PRESSED));
        boolean quiet = c.isMenuBarItem();

        float radius = quiet ? tokens.shapes().small() : tokens.shapes().extraSmall();
        var shape = rounded(box, radius);
        if (quiet) {
            if (!disabled) {
                feedback.paint(c, canvas, box, shape, colors.onSurface(), hover, focused, active, null);
            }
            String caption = c.displayLabel();
            var ink = disabled ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA)
                    : caption.isEmpty() ? colors.onSurfaceVariant() : colors.onSurface();
            @Nullable var title = label(c, caption.isEmpty() ? c.placeholder() : caption,
                    tokens.typography().labelLarge());
            canvas.withClip(box, clip -> centered(clip, box, title, ink));
            outerFocusRing(c, canvas, box, box, radius, null, tokens);
            return;
        }

        // Non-menu-bar outlined pickers remain transparent with no ripple or outer focus ring overlap.
        float strokeTarget = active || focused ? 3f : 1f;
        float strokeW = feedback.spring("stroke").animateTo(c, strokeTarget, tokens.motion().fastEffects());
        var edge = disabled ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTAINER_ALPHA)
                : active || focused ? colors.primary()
                : hover ? colors.onSurface() : colors.outline();
        border(canvas, box, radius, strokeW, edge);

        String caption = c.displayLabel();
        var ink = disabled ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA)
                : caption.isEmpty() ? colors.onSurfaceVariant() : colors.onSurface();
        @Nullable var title = label(c, caption.isEmpty() ? c.placeholder() : caption,
                tokens.typography().bodyLarge());
        float span = length(c, box);
        var body = slot(c, box, 16f, Math.max(0f, span - 52f), thickness(c, box));
        if (!body.isEmpty()) {
            canvas.withClip(body, clip -> text(c, clip, body, 0f, title, ink));
        }
        var arrowColor = disabled ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA)
                : colors.onSurfaceVariant();
        var arrowBox = slot(c, box, span - 36f, 24f, 24f);
        canvas.withClip(box, clip -> {
            if (c.isOpen()) {
                drawChevronUp(clip, arrowBox, arrowColor, 1.8f);
            } else {
                drawChevronDown(clip, arrowBox, arrowColor, 1.8f);
            }
        });
    }

    /// Uses MD3 `8dp` vertical panel padding.
    @Override protected float panelPadding(C c) { return 8f; }

    /// Uses MD3 `17dp` divider slot height.
    @Override protected float separatorExtent(C c) { return 17f; }

    /// Uses MD3 `48dp` (`44dp` expressive) menu row height and `17dp` separator slots, expanding for custom content.
    @Override protected float rowExtent(C c, int index) {
        if (isSeparatorItem(c, index)) return 17f;
        float base = tokens(c).motion().expressive() ? 44f : 48f;
        float custom = super.rowExtent(c, index);
        return Math.max(base, custom);
    }

    /// Uses MD3 `12dp` gap before trailing shortcut hints.
    @Override protected float shortcutGap() { return 12f; }

    /// Returns MD3 contrasting foreground ink for custom popup row content.
    @Override protected Color rowInk(C c, int index, boolean active, boolean selected, boolean disabled) {
        var colors = tokens(c).colors();
        return disabled ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA)
                : selected ? colors.onSecondaryContainer() : colors.onSurface();
    }

    /// Clamps minimum MD3 menu panel width to `112dp`.
    @Override protected float minPanelWidth(C c, int parent, Rect b, boolean vertical) {
        return isComboPopup(c) ? Math.max(112f, vertical ? b.height() : b.width()) : 112f;
    }

    /// Clamps maximum MD3 menu panel width to `280dp`.
    @Override protected float maxPanelWidth(C c) { return 280f; }

    /// Computes leading gutter (`12dp` pad, plus `20/24dp` icon + `12dp` gap when indicators exist).
    @Override protected float leadingGutter(C c, int parent) {
        boolean expressive = tokens(c).motion().expressive();
        float iconEdge = expressive ? 20f : 24f;
        return isComboPopup(c) ? 12f + iconEdge + 12f : 12f;
    }

    /// Computes trailing gutter (`12dp` pad, plus `20/24dp` submenu icon + `12dp` gap when branches exist).
    @Override protected float trailingGutter(C c, boolean branches, int index) {
        float iconEdge = tokens(c).motion().expressive() ? 20f : 24f;
        return branches ? 12f + iconEdge + 12f : 12f;
    }

    /// Shapes popup row labels with MD3 `labelLarge`.
    @Override protected @Nullable TextLayoutResult measureItemLabel(C c, String text) {
        return label(c, text, tokens(c).typography().labelLarge());
    }

    /// Paints a full-width `1dp` `outlineVariant` menu divider centered inside the `17dp` slot.
    @Override protected void paintSeparator(C c, Canvas canvas, Rect r, boolean vertical) {
        var color = tokens(c).colors().outlineVariant();
        var line = vertical ? new Rect(r.centerX() - 0.5f, r.y(), 1f, r.height())
                : new Rect(r.x(), r.centerY() - 0.5f, r.width(), 1f);
        canvas.fillRect(line, Brush.solid(color));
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

    /// Keeps accepted selection distinct from hover/focus state layers and draws `3dp` inner focus ring.
    @Override protected void paintRowBackground(C c, Canvas canvas, Rect row, int itemIndex,
                                                 boolean active, boolean selected, boolean disabled) {
        var tokens = tokens(c);
        var colors = tokens.colors();
        if (selected) canvas.fillRect(row, Brush.solid(colors.secondaryContainer()));
        boolean keyboardFocus = active && !disabled && c.hasPseudoState(PseudoState.FOCUS_VISIBLE);
        float target = active && !disabled
                ? (keyboardFocus ? M3StateLayer.FOCUS_ALPHA : M3StateLayer.HOVER_ALPHA) : 0f;
        float alpha = feedback.spring(itemIndex).animateTo(c, target, tokens.motion().fastEffects());
        var layerInk = selected ? colors.onSecondaryContainer() : colors.onSurface();
        if (alpha > 0f) canvas.fillRect(row, Brush.solid(withAlpha(layerInk, alpha)));
        if (keyboardFocus) border(canvas, row, 0f, 3f, colors.secondary());
    }

    /// Paints MD3 menu row checkmarks, branch chevrons, shortcut hints, and `labelLarge` captions.
    @Override protected void paintRowContent(C c, Canvas canvas, Rect r, int i, boolean vertical, boolean rtl,
                                              float lead, boolean active, boolean selected, boolean disabled) {
        var tokens = tokens(c);
        var colors = tokens.colors();
        float iconEdge = tokens.motion().expressive() ? 20f : 24f;
        var ink = disabled ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA)
                : selected ? colors.onSecondaryContainer() : colors.onSurface();
        var secondaryInk = disabled ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA)
                : selected ? colors.onSecondaryContainer() : colors.onSurfaceVariant();
        if (isBranchItem(c, i)) {
            var arrow = vertical ? StandardIcon.CHEVRON_DOWN
                    : rtl ? StandardIcon.CHEVRON_LEFT : StandardIcon.CHEVRON_RIGHT;
            var icon = vertical ? new Rect(r.centerX() - iconEdge / 2f, r.maxY() - 12f - iconEdge, iconEdge, iconEdge)
                    : new Rect(rtl ? r.x() + 12f : r.maxX() - 12f - iconEdge, r.centerY() - iconEdge / 2f,
                            iconEdge, iconEdge);
            VectorIcons.paint(canvas, arrow, icon, active ? ink : secondaryInk, 1.8f);
        }
        if (selected) {
            var checkRect = vertical
                    ? new Rect(r.centerX() - iconEdge / 2f, r.y() + 12f, iconEdge, iconEdge)
                    : new Rect(rtl ? r.maxX() - 12f - iconEdge : r.x() + 12f, r.centerY() - iconEdge / 2f,
                            iconEdge, iconEdge);
            VectorIcons.paint(canvas, StandardIcon.CHECK, checkRect, ink, 1.8f);
        }
        float trailing = trailingGutter(c, isBranchItem(c, i), i);
        String shortcut = itemHint(c, i);
        if (!shortcut.isEmpty()) {
            var hint = itemHintLayout(c, shortcut);
            float size = textInlineSize(shortcut, hint, vertical);
            var area = vertical ? new Rect(r.x(), r.maxY() - trailing - size, r.width(), size)
                    : new Rect(rtl ? r.x() + trailing : r.maxX() - trailing - size, r.y(), size, r.height());
            drawStartText(canvas, area, hint, secondaryInk, vertical, rtl);
            trailing += size + 12f;
        }
        if (!hasCustomContentAt(c, i)) {
            var labelArea = vertical
                    ? new Rect(r.x(), r.y() + lead, r.width(), Math.max(0f, r.height() - lead - trailing))
                    : new Rect(r.x() + (rtl ? trailing : lead), r.y(),
                            Math.max(0f, r.width() - lead - trailing), r.height());
            drawStartText(canvas, labelArea, measureItemLabel(c, itemLabel(c, i)), ink, vertical, rtl);
        }
    }
}
