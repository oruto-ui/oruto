package org.glavo.oruto.widgets;

import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.*;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.text.*;
import java.util.List;
import org.jetbrains.annotations.*;

/// Flow layout with logical inline wrapping and block progression.
@NotNullByDefault
public final class TagGroupWidget extends ContainerWidget {
    private float gap = 6;
    private boolean wrap = true;

    private TagGroupWidget(List<TagWidget> tags) { children(tags.toArray(Widget[]::new)); }
    public static TagGroupWidget of(List<TagWidget> tags) { return new TagGroupWidget(tags); }
    public static TagGroupWidget of(TagWidget... tags) { return of(List.of(tags)); }
    /// Sets the logical spacing between tags.
    public TagGroupWidget gap(float spacing) {
        checkMutation();
        gap = Math.max(0, spacing);
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Controls whether tags wrap onto additional lines.
    public TagGroupWidget wrap(boolean enabled) {
        checkMutation();
        wrap = enabled;
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        var mode = cx.writingMode();
        float available = limits.maxInline(mode);
        float inline = 0, block = 0, line = 0, used = 0;
        var loose = BoxConstraints.fromLogical(mode, 0, available, 0, limits.maxBlock(mode));
        var tags = children();
        for (int i = 0; i < tags.size(); i++) {
            var m = cx.layout(tags.get(i), loose);
            if (wrap && inline > 0 && inline + gap + m.inlineSize(mode) > available) {
                block += line + gap;
                inline = line = 0;
            }
            inline += (inline == 0 ? 0 : gap) + m.inlineSize(mode);
            line = Math.max(line, m.blockSize(mode));
            used = Math.max(used, inline);
        }
        float width = Math.clamp(used, limits.minInline(mode), available);
        float height = Math.clamp(block + line, limits.minBlock(mode), limits.maxBlock(mode));
        boolean rtl = !mode.isVertical() && environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
        inline = block = line = 0;
        for (int i = 0; i < tags.size(); i++) {
            var tag = tags.get(i);
            var m = cx.metrics(tag);
            if (wrap && inline > 0 && inline + gap + m.inlineSize(mode) > available) {
                block += line + gap;
                inline = line = 0;
            }
            if (inline > 0) inline += gap;
            if (mode.isVertical()) cx.place(tag, mode == WritingMode.VERTICAL_RL ? height - block - m.width() : block, inline);
            else cx.place(tag, rtl ? width - inline - m.width() : inline, block);
            inline += m.inlineSize(mode);
            line = Math.max(line, m.blockSize(mode));
        }
        return mode.isVertical() ? LayoutMetrics.of(height, width) : LayoutMetrics.of(width, height);
    }
}
