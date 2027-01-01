package org.glavo.oruto.widgets;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.core.control.SubPart;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.text.TextLayoutResult;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Equal inline cells and retained captions for one radio group skin.
@NotNullByDefault
public final class RadioGroupSkinLayout {
    /// Labels shaped in option order during measurement.
    private final List<@Nullable TextLayoutResult> captions = new ArrayList<>();

    /// Creates an empty layout.
    public RadioGroupSkinLayout() {}

    /// Reserves the longest caption and the theme's indicator space in every cell.
    public LayoutMetrics measure(RadioGroupWidget<?> c, BoxConstraints limits, float inset, float thickness,
                                 Function<String, @Nullable TextLayoutResult> shape) {
        captions.clear();
        float longest = 0f;
        for (var option : c.options()) {
            @Nullable var caption = shape.apply(option.label());
            captions.add(caption);
            longest = Math.max(longest, SkinDrawing.advance(c, caption, option.label()));
        }
        return SkinDrawing.measureBox(c, limits, (longest + inset) * captions.size(), thickness);
    }

    /// Returns a measured caption, or null when text shaping is unavailable.
    public @Nullable TextLayoutResult caption(int index) {
        return index < captions.size() ? captions.get(index) : null;
    }

    /// Stacks vertical writing from top to bottom and mirrors horizontal right-to-left layouts.
    public static Rect cell(RadioGroupWidget<?> c, Rect box, int index) {
        int count = c.options().size();
        float length = SkinDrawing.length(c, box);
        float start = length * index / count;
        float end = length * (index + 1) / count;
        return SkinDrawing.slot(c, box, start, end - start, SkinDrawing.thickness(c, box));
    }

    /// Exposes the painted bounds of every choice, including disabled options.
    public static @Unmodifiable List<SubPart> subParts(RadioGroupWidget<?> c, Rect box) {
        var parts = new ArrayList<SubPart>(c.options().size());
        for (int i = 0; i < c.options().size(); i++) {
            var item = c.options().get(i);
            parts.add(new SubPart(c.part(i), cell(c, box, i), !item.disabled(), true,
                    SemanticRole.RADIO, item.label(), null, null, null));
        }
        return List.copyOf(parts);
    }
}
