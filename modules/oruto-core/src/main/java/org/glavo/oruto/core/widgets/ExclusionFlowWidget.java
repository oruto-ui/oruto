package org.glavo.oruto.core.widgets;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.text.LineExclusion;
import org.glavo.oruto.text.TextDirection;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Editorial single-pass container wrapping a flowing {@link TextWidget} or {@link RichTextWidget}
/// around leading/trailing floating widgets (images, pull-quotes, or drop-caps).
///
/// Every floating widget and the text body are measured strictly once per layout pass.
@NotNullByDefault
public final class ExclusionFlowWidget extends ContainerWidget {
    /// Floating items anchored along start/end edges.
    private @Unmodifiable List<FloatingItem> floats = List.of();
    /// Materialized floating widgets matching {@link #floats}.
    private List<Widget> floatWidgets = List.of();
    /// Flowing body text widget ({@link TextWidget} or {@link RichTextWidget}).
    private @Nullable TextBlock bodyWidget;

    /// Creates an empty exclusion flow container.
    public ExclusionFlowWidget() {}

    /// Creates an exclusion flow wrapping {@code body} around {@code floats}.
    public static ExclusionFlowWidget of(WidgetSpec body, FloatingItem... floats) {
        return new ExclusionFlowWidget().floats(List.of(floats)).body(body);
    }

    /// Creates an exclusion flow wrapping {@code body} around {@code floats}.
    public static ExclusionFlowWidget of(WidgetSpec body, List<FloatingItem> floats) {
        return new ExclusionFlowWidget().floats(floats).body(body);
    }

    /// Replaces the floating items list.
    public ExclusionFlowWidget floats(FloatingItem... items) {
        return floats(List.of(items));
    }

    /// Replaces the floating items list from a snapshot.
    public ExclusionFlowWidget floats(List<FloatingItem> items) {
        checkMutation();
        floats = List.copyOf(Objects.requireNonNull(items, "items"));
        rebuildChildren();
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets the flowing text body (must materialize to a {@link TextWidget} or {@link RichTextWidget}).
    public ExclusionFlowWidget body(WidgetSpec spec) {
        checkMutation();
        Widget materialized = Objects.requireNonNull(spec, "spec").materialize();
        if (!(materialized instanceof TextBlock textBlock)) {
            throw new IllegalArgumentException(
                    "ExclusionFlow body must materialize to TextWidget or RichTextWidget, got "
                            + materialized.getClass().getName());
        }
        bodyWidget = textBlock;
        rebuildChildren();
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets the flowing text body directly.
    public ExclusionFlowWidget body(TextBlock widget) {
        checkMutation();
        bodyWidget = Objects.requireNonNull(widget, "widget");
        rebuildChildren();
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    private void rebuildChildren() {
        var nextFloats = new ArrayList<Widget>(floats.size());
        var all = new ArrayList<Widget>(floats.size() + (bodyWidget == null ? 0 : 1));
        for (var item : floats) {
            Widget w = item.content().materialize();
            nextFloats.add(w);
            all.add(w);
        }
        floatWidgets = List.copyOf(nextFloats);
        if (bodyWidget != null) {
            all.add(bodyWidget);
        }
        super.children(all);
    }

    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
        if (bodyWidget == null && floatWidgets.isEmpty()) {
            return LayoutMetrics.of(constraints.minWidth(), constraints.minHeight());
        }
        float maxW = constraints.maxWidth();
        float maxFloatW = Float.isFinite(maxW) ? Math.max(0f, maxW * 0.65f) : Float.POSITIVE_INFINITY;
        boolean rtl = environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;

        float leftY = 0f;
        float rightY = 0f;
        float maxFloatBottom = 0f;
        float[] floatX = new float[floatWidgets.size()];
        float[] floatY = new float[floatWidgets.size()];
        var exclusions = new ArrayList<LineExclusion>(floatWidgets.size());

        // 1. Measure every floating item strictly once and record its exclusion region.
        for (int i = 0; i < floatWidgets.size(); i++) {
            var item = floats.get(i);
            var w = floatWidgets.get(i);
            var metrics = cx.layout(w, new BoxConstraints(0f, maxFloatW, 0f, Float.POSITIVE_INFINITY));
            boolean physicalLeft = (item.edge() == FloatEdge.START) != rtl;
            if (physicalLeft) {
                float x = 0f;
                float y = leftY;
                floatX[i] = x;
                floatY[i] = y;
                float exclW = metrics.width() + item.marginInline();
                float exclH = metrics.height() + item.marginBlock();
                exclusions.add(new LineExclusion(0f, y, exclW, exclH));
                leftY += exclH;
                maxFloatBottom = Math.max(maxFloatBottom, y + metrics.height());
            } else {
                float containerW = Float.isFinite(maxW) ? maxW : metrics.width() + item.marginInline();
                float x = Math.max(0f, containerW - metrics.width());
                float y = rightY;
                floatX[i] = x;
                floatY[i] = y;
                float exclW = metrics.width() + item.marginInline();
                float exclH = metrics.height() + item.marginBlock();
                float exclStart = Math.max(0f, containerW - exclW);
                exclusions.add(new LineExclusion(exclStart, y, exclW, exclH));
                rightY += exclH;
                maxFloatBottom = Math.max(maxFloatBottom, y + metrics.height());
            }
        }

        // 2. Apply computed exclusions to the text body without mutating dirty flags and measure it once.
        float bodyW = 0f;
        float bodyH = 0f;
        if (bodyWidget != null) {
            var imm = List.copyOf(exclusions);
            switch (bodyWidget) {
                case TextWidget tw -> tw.setMeasureExclusions(imm);
                case RichTextWidget rw -> rw.setMeasureExclusions(imm);
            }
            var bm = cx.layout(bodyWidget, constraints);
            cx.place(bodyWidget, 0f, 0f);
            bodyW = bm.width();
            bodyH = bm.height();
        }

        // 3. Place floating items on top of the text coordinate space.
        for (int i = 0; i < floatWidgets.size(); i++) {
            cx.place(floatWidgets.get(i), floatX[i], floatY[i]);
        }

        float totalW = Float.isFinite(maxW) ? Math.max(bodyW, constraints.minWidth()) : bodyW;
        float totalH = Math.max(bodyH, maxFloatBottom);
        Size size = constraints.constrain(new Size(totalW, totalH));
        return LayoutMetrics.of(size.width(), size.height());
    }

    @Override
    public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
        boolean inline = kind == IntrinsicKind.MIN_INLINE || kind == IntrinsicKind.MAX_INLINE;
        float result = 0f;
        for (var child : children()) {
            float v = cx.intrinsic(child);
            result = inline ? result + v : Math.max(result, v);
        }
        return result;
    }
}
