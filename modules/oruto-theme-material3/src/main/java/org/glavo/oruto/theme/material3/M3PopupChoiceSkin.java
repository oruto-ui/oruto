package org.glavo.oruto.theme.material3;

import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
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
import org.jetbrains.annotations.Unmodifiable;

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

    /// Uses MD3 `8dp` vertical panel padding (or `4dp` card padding when grouped).
    @Override protected float panelPadding(C c) { return M3Styles.menuGrouped(c) ? 4f : 8f; }

    /// Uses MD3 `17dp` divider slot height (or `12dp` = `4dp` pad + `4dp` gap + `4dp` pad when grouped).
    @Override protected float separatorExtent(C c) { return M3Styles.menuGrouped(c) ? 12f : 17f; }

    /// Uses MD3 `48dp` (`44dp` expressive) menu row height and separator slot heights, expanding for custom content.
    @Override protected float rowExtent(C c, int index) {
        if (isSeparatorItem(c, index)) return separatorExtent(c);
        float base = tokens(c).motion().expressive() ? 44f : 48f;
        float custom = super.rowExtent(c, index);
        return Math.max(base, custom);
    }

    /// Uses MD3 `12dp` gap before trailing shortcut hints.
    @Override protected float shortcutGap() { return 12f; }

    /// Returns MD3 contrasting foreground ink for custom popup row content.
    @Override protected Color rowInk(C c, int index, boolean active, boolean selected, boolean disabled) {
        var colors = tokens(c).colors();
        if (M3Styles.menuStyle(c) == M3MenuStyle.VIBRANT) {
            if (disabled) return withAlpha(colors.onTertiaryContainer(), M3StateLayer.DISABLED_CONTENT_ALPHA);
            return (selected || active) ? colors.onTertiary() : colors.onTertiaryContainer();
        }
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

    /// Paints a full-width `1dp` `outlineVariant` menu divider centered inside the `17dp` slot (omitted when grouped).
    @Override protected void paintSeparator(C c, Canvas canvas, Rect r, boolean vertical) {
        if (M3Styles.menuGrouped(c)) return;
        var colors = tokens(c).colors();
        var color = M3Styles.menuStyle(c) == M3MenuStyle.VIBRANT
                ? withAlpha(colors.onTertiaryContainer(), 0.24f)
                : colors.outlineVariant();
        var line = vertical ? new Rect(r.centerX() - 0.5f, r.y(), 1f, r.height())
                : new Rect(r.x(), r.centerY() - 0.5f, r.width(), 1f);
        canvas.fillRect(line, Brush.solid(color));
    }

    /// Keeps row clipping aligned with the four-unit menu corners (or `16dp` for Vibrant/grouped menus).
    @Override protected RoundedRect panelShape(C c, Rect panel) {
        var tokens = tokens(c);
        boolean expressiveRadius = M3Styles.menuGrouped(c) || M3Styles.menuStyle(c) == M3MenuStyle.VIBRANT;
        float r = expressiveRadius ? tokens.shapes().large() : tokens.shapes().extraSmall();
        return rounded(panel, r);
    }

    /// Elevated tonal menu surface (`surfaceContainer` for Standard, `tertiaryContainer` for Vibrant).
    @Override protected void paintPanelBackground(C c, Canvas canvas, Rect panel) {
        var colors = tokens(c).colors();
        var shape = panelShape(c, panel);
        Material3Elevation.drawElevation(canvas, shape, colors, 2, 1f);
        Color fill = M3Styles.menuStyle(c) == M3MenuStyle.VIBRANT
                ? colors.tertiaryContainer()
                : colors.surfaceContainer();
        canvas.fillRoundedRect(shape, Brush.solid(fill));
    }

    /// Retains an explicit outline in high contrast.
    @Override protected void paintPanelBorder(C c, Canvas canvas, RoundedRect shape, float scale) {
        if (c.theme().appearance() == ThemeAppearance.HIGH_CONTRAST) {
            canvas.strokeRoundedRect(shape, 1f, Brush.solid(tokens(c).colors().outline()));
        }
    }

    /// Keeps accepted selection distinct from hover/focus state layers and renders Vibrant `12dp` inset pills.
    @Override protected void paintRowBackground(C c, Canvas canvas, Rect row, int itemIndex,
                                                 boolean active, boolean selected, boolean disabled) {
        var tokens = tokens(c);
        var colors = tokens.colors();
        boolean vibrant = M3Styles.menuStyle(c) == M3MenuStyle.VIBRANT;
        boolean keyboardFocus = active && !disabled && c.hasPseudoState(PseudoState.FOCUS_VISIBLE);
        if (vibrant) {
            var pill = RoundedRect.of(row.inset(4f, 1f), CornerRadii.all(tokens.shapes().medium()));
            if ((selected || active) && !disabled) {
                canvas.fillRoundedRect(pill, Brush.solid(colors.tertiary()));
            }
            float target = active && !disabled
                    ? (keyboardFocus ? M3StateLayer.FOCUS_ALPHA : M3StateLayer.HOVER_ALPHA) : 0f;
            float alpha = feedback.spring(itemIndex).animateTo(c, target, tokens.motion().fastEffects());
            if (alpha > 0f && !selected && !active) {
                canvas.fillRoundedRect(pill, Brush.solid(withAlpha(colors.onTertiaryContainer(), alpha)));
            }
            if (keyboardFocus) {
                canvas.strokeRoundedRect(pill, 2f, Brush.solid(colors.onTertiary()));
            }
            return;
        }
        if (selected) canvas.fillRect(row, Brush.solid(colors.secondaryContainer()));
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
        boolean vibrant = M3Styles.menuStyle(c) == M3MenuStyle.VIBRANT;
        float iconEdge = tokens.motion().expressive() ? 20f : 24f;
        var ink = vibrant
                ? (disabled ? withAlpha(colors.onTertiaryContainer(), M3StateLayer.DISABLED_CONTENT_ALPHA)
                        : (selected || active) ? colors.onTertiary() : colors.onTertiaryContainer())
                : (disabled ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA)
                        : selected ? colors.onSecondaryContainer() : colors.onSurface());
        var secondaryInk = vibrant ? ink
                : (disabled ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA)
                        : selected ? colors.onSecondaryContainer() : colors.onSurfaceVariant());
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

    /// Partitions menu rows at separators into separate rounded group cards (`16dp` outer / `4dp` facing,
    /// `4dp` transparent gap, per-group Level 2 shadow) when {@link M3Styles#menuGrouped(Widget)} is enabled.
    @Override
    protected void paintPanel(C c, Canvas canvas, Rect box, @Unmodifiable List<PanelRow> rows,
                              int parent, float lead, boolean vertical, boolean rtl,
                              boolean reverse, float pad, float scale) {
        if (!M3Styles.menuGrouped(c)) {
            super.paintPanel(c, canvas, box, rows, parent, lead, vertical, rtl, reverse, pad, scale);
            return;
        }
        var groups = new ArrayList<List<PanelRow>>();
        var current = new ArrayList<PanelRow>();
        for (var slot : rows) {
            if (isSeparatorItem(c, slot.index())) {
                if (!current.isEmpty()) {
                    groups.add(current);
                    current = new ArrayList<>();
                }
            } else {
                current.add(slot);
            }
        }
        if (!current.isEmpty()) groups.add(current);
        if (groups.isEmpty()) return;

        var tokens = tokens(c);
        var colors = tokens.colors();
        Color cardFill = M3Styles.menuStyle(c) == M3MenuStyle.VIBRANT
                ? colors.tertiaryContainer()
                : colors.surfaceContainer();
        float outer = tokens.shapes().large();
        float inner = tokens.shapes().extraSmall();

        for (int g = 0; g < groups.size(); g++) {
            var group = groups.get(g);
            Rect first = group.getFirst().rect();
            Rect last = group.getLast().rect();
            Rect cardRect = vertical
                    ? new Rect(Math.min(first.x(), last.x()) - pad, box.y(),
                            Math.max(first.maxX(), last.maxX()) - Math.min(first.x(), last.x()) + pad * 2f,
                            box.height())
                    : new Rect(box.x(), first.y() - pad, box.width(), (last.maxY() - first.y()) + pad * 2f);
            float startR = g == 0 ? outer : inner;
            float endR = g == groups.size() - 1 ? outer : inner;
            CornerRadii radii = vertical
                    ? (reverse ? new CornerRadii(endR, startR, startR, endR) : new CornerRadii(startR, endR, endR, startR))
                    : new CornerRadii(startR, startR, endR, endR);
            var cardShape = RoundedRect.of(cardRect, radii);
            Material3Elevation.drawElevation(canvas, cardShape, colors, 2, 1f);
            canvas.fillRoundedRect(cardShape, Brush.solid(cardFill));
            canvas.withClip(cardShape, clip -> {
                for (var slot : group) {
                    int itemIndex = slot.index();
                    Rect r = slot.rect();
                    boolean active = isActiveItem(c, itemIndex);
                    boolean selected = isSelectedItem(c, itemIndex);
                    boolean disabled = isDisabledItem(c, itemIndex);
                    paintRowBackground(c, clip, r, itemIndex, active, selected, disabled);
                    paintRowContent(c, clip, r, itemIndex, vertical, rtl, lead, active, selected, disabled);
                }
            });
            paintPanelBorder(c, canvas, cardShape, scale);
        }
    }
}
