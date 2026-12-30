package org.glavo.oruto.theme.material3;

import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.control.SubPart;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.widgets.RadioGroupWidget;
import org.glavo.oruto.theme.Density;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.theme.material3.M3Drawing.*;

/// Material Design 3 radio group (`20x20dp` outer ring + `10dp` inner dot inside a `40x40dp` halo).
@NotNullByDefault
final class M3RadioGroupSkin<T> extends M3InteractiveSkin<RadioGroupWidget<T>> {
    /// Cached option captions aligned with `c.options()`.
    private final List<@Nullable TextLayoutResult> captions = new ArrayList<>();

    /// Lays out equal option cells along the inline axis or stacked vertically using `bodyLarge`.
    @Override
    public LayoutMetrics measure(RadioGroupWidget<T> c, LayoutContext cx, BoxConstraints limits) {
        captions.clear();
        var role = tokens(c).typography().bodyLarge();
        float longest = 0f;
        for (var option : c.options()) {
            @Nullable var shaped = label(c, option.label(), role);
            captions.add(shaped);
            longest = Math.max(longest, advance(c, shaped, option.label()));
        }
        float rowHeight = c.theme().density() == Density.COMPACT ? 40f : 48f;
        int count = captions.size();
        float cellWidth = longest + rowHeight + 8f;
        return c.isVerticalWriting()
                ? measureBox(c, limits, cellWidth, rowHeight * count)
                : measureBox(c, limits, cellWidth * count, rowHeight);
    }

    /// Computes physical bounds for option `i` respecting RTL and vertical writing modes.
    private Rect cell(RadioGroupWidget<T> c, Rect box, int i) {
        int count = Math.max(1, c.options().size());
        boolean reverse = c.isRtlHorizontal()
                || c.environment().get(Environment.WRITING_MODE) == WritingMode.VERTICAL_RL;
        float w = box.width() / count;
        return new Rect(box.x() + (reverse ? count - 1 - i : i) * w, box.y(), w, box.height());
    }

    /// Exposes one accessible radio `SubPart` per option.
    @Override
    public @Unmodifiable List<SubPart> subParts(RadioGroupWidget<T> c, Rect box) {
        var parts = new ArrayList<SubPart>(c.options().size());
        for (int i = 0; i < c.options().size(); i++) {
            var item = c.options().get(i);
            parts.add(new SubPart(c.part(i), cell(c, box, i), !item.disabled(), true,
                    SemanticRole.RADIO, item.label(), null, null, null));
        }
        return List.copyOf(parts);
    }

    /// Paints MD3 radio halos, outer rings, inner dots, captions, and per-option focus rings.
    @Override
    public void paint(RadioGroupWidget<T> c, Canvas canvas, Rect box, float scale) {
        var tokens = tokens(c);
        var colors = tokens.colors();
        for (int i = 0; i < captions.size(); i++) {
            var area = cell(c, box, i);
            if (area.isEmpty()) continue;
            var part = c.part(i);
            var item = c.options().get(i);
            boolean selected = item.value().equals(c.selected());
            boolean disabled = item.disabled() || c.isEffectivelyDisabled();
            boolean hovered = !disabled && c.hasPartPseudoState(part, PseudoState.HOVERED);
            boolean focused = !disabled && c.hasPartPseudoState(part, PseudoState.FOCUS_VISIBLE);
            boolean pressed = !disabled && c.hasPartPseudoState(part, PseudoState.PRESSED);

            float rowTarget = c.theme().density() == Density.COMPACT ? 40f : 48f;
            float haloSize = Math.min(40f, thickness(c, area));
            float slotSpan = Math.min(rowTarget, thickness(c, area));
            float haloOffset = Math.max(0f, (slotSpan - haloSize) / 2f);
            var halo = slot(c, area, haloOffset, haloSize, haloSize);
            var ink = disabled ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA)
                    : selected ? colors.primary()
                    : hovered || focused || pressed ? colors.onSurface() : colors.onSurfaceVariant();
            var restHalo = selected ? colors.primary() : colors.onSurface();
            var pressHalo = selected ? colors.onSurface() : colors.primary();

            @Nullable var caption = captions.get(i);
            float pop = feedback.spring(i).animateTo(c, selected ? 1f : 0f, tokens.motion().fastSpatial());
            canvas.withClip(area, clip -> {
                if (!disabled) feedback.halo(c, clip, halo, restHalo, pressHalo, hovered, focused, pressed, part);
                clip.strokeCircle(halo.centerX(), halo.centerY(), 9f, 2f, Brush.solid(ink));
                if (pop > 0f) {
                    clip.fillCircle(halo.centerX(), halo.centerY(), 5f * pop, Brush.solid(ink));
                }
                var labelInk = disabled ? withAlpha(colors.onSurface(), M3StateLayer.DISABLED_CONTENT_ALPHA)
                        : colors.onSurface();
                text(c, clip, area, slotSpan + 4f, caption, labelInk);
            });
            outerFocusRing(c, canvas, area, halo, haloSize / 2f, part, tokens);
        }
    }
}
