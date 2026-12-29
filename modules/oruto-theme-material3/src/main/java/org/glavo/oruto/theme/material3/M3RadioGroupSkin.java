package org.glavo.oruto.theme.material3;

import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.control.ControlSkin;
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
import org.glavo.oruto.widgets.RadioGroup;
import org.glavo.oruto.widgets.theme.ControlSize;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import static org.glavo.oruto.theme.material3.M3Drawing.*;

/// Material Design 3 radio group (`20x20dp` outer ring + `10dp` inner dot inside a `40x40dp` halo).
@NotNullByDefault
final class M3RadioGroupSkin<T> implements ControlSkin<RadioGroup<T>> {
    /// Cached option captions aligned with `c.options()`.
    private final List<@Nullable TextLayoutResult> captions = new ArrayList<>();

    /// Lays out equal option cells along the inline axis or stacked vertically.
    @Override
    public LayoutMetrics measure(RadioGroup<T> c, LayoutContext cx, BoxConstraints limits) {
        captions.clear();
        float longest = 0f;
        for (var option : c.options()) {
            @Nullable var shaped = label(c, option.label(), ControlSize.M, 400);
            captions.add(shaped);
            longest = Math.max(longest, advance(c, shaped, option.label()));
        }
        float rowHeight = Math.max(40f, height(c.theme(), ControlSize.M));
        int count = captions.size();
        float cellWidth = longest + rowHeight + 8f;
        return c.isVerticalWriting()
                ? measureBox(c, limits, cellWidth, rowHeight * count)
                : measureBox(c, limits, cellWidth * count, rowHeight);
    }

    /// Computes physical bounds for option `i` respecting RTL and vertical writing modes.
    private Rect cell(RadioGroup<T> c, Rect box, int i) {
        int count = Math.max(1, c.options().size());
        boolean reverse = c.isRtlHorizontal()
                || c.environment().get(Environment.WRITING_MODE) == WritingMode.VERTICAL_RL;
        float w = box.width() / count;
        return new Rect(box.x() + (reverse ? count - 1 - i : i) * w, box.y(), w, box.height());
    }

    /// Exposes one accessible radio `SubPart` per option.
    @Override
    public @Unmodifiable List<SubPart> subParts(RadioGroup<T> c, Rect box) {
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
    public void paint(RadioGroup<T> c, Canvas canvas, Rect box, float scale) {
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
            boolean focused = !disabled && c.hasPartPseudoState(part, PseudoState.FOCUSED);
            boolean pressed = !disabled && c.hasPartPseudoState(part, PseudoState.PRESSED);

            float haloSize = Math.min(40f, thickness(c, area));
            var halo = slot(c, area, 0f, haloSize, haloSize);
            var ink = disabled ? withAlpha(colors.onSurface(), 0.38f)
                    : selected ? colors.primary() : colors.onSurfaceVariant();

            @Nullable var caption = captions.get(i);
            canvas.withClip(area, clip -> {
                if (!disabled && (hovered || focused || pressed)) {
                    float alpha = M3StateLayer.alpha(hovered, focused, pressed, false);
                    clip.fillCircle(halo.centerX(), halo.centerY(), haloSize / 2f,
                            Brush.solid(M3StateLayer.overlayColor(selected ? colors.primary() : colors.onSurface(), alpha)));
                }
                clip.strokeCircle(halo.centerX(), halo.centerY(), 9f, 2f, Brush.solid(ink));
                if (selected) {
                    clip.fillCircle(halo.centerX(), halo.centerY(), 5f, Brush.solid(ink));
                }
                var labelInk = disabled ? withAlpha(colors.onSurface(), 0.38f) : colors.onSurface();
                text(c, clip, area, haloSize + 4f, caption, labelInk);
            });
            focusRing(c, canvas, area, halo, haloSize / 2f, part, tokens);
        }
    }
}
