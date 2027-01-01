package org.glavo.oruto.devtools.ui;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.EventRouteHop;
import org.glavo.oruto.core.input.EventRouteKind;
import org.glavo.oruto.core.input.EventRouteTrace;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.KeyEvent;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.widgets.FlexLayoutData;
import org.glavo.oruto.core.widgets.RowWidget;
import org.glavo.oruto.devtools.DevToolsSession;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// DevTools Events tab containing capture controls, kind filter pills, and a virtualized route trace list.
@NotNullByDefault
final class DevToolsEventsPanel extends ContainerWidget {
    /// Owning inspector session supplying telemetry and selection callbacks.
    private final DevToolsSession session;
    /// Pause/Resume capture toggle button.
    private final ActionButtonWidget pauseButton;
    /// Toggle hiding high-frequency pointer move/hover traces (default ON).
    private final ActionButtonWidget hideMoveButton;
    /// Toggle showing only consumed/prevented traces.
    private final ActionButtonWidget consumedOnlyButton;
    /// Filter pills indexed by {@link EventRouteKind}.
    private final List<FilterPill> kindPills;
    /// Virtualized scrollable trace and hop timeline view.
    private final EventRows rows;

    /// Associates a kind filter pill button with its {@link EventRouteKind}.
    @NotNullByDefault
    private record FilterPill(EventRouteKind kind, ActionButtonWidget button) {}

    /// One flattened virtual row representing either a trace summary or an expanded hop entry.
    @NotNullByDefault
    private record EventLine(
            String text,
            String badge,
            @Nullable Color badgeColor,
            long traceSequence,
            @Nullable MountId hopWidgetId,
            int indent,
            boolean consumed,
            boolean selected) {}

    /// Builds the Events tab controls and virtualized timeline.
    DevToolsEventsPanel(DevToolsSession session) {
        this.session = session;
        pauseButton = button("Pause", () -> session.setEventTracingPaused(!session.state().eventTracingPaused().peek()))
                .bindLabel(() -> session.state().eventTracingPaused().get() ? "Resume" : "Pause");
        var clearButton = button("Clear", session::clearEventTraces);
        hideMoveButton = button("Hide move",
                () -> session.setHidePointerMoveHover(!session.state().hidePointerMoveHover().peek()));
        consumedOnlyButton = button("Consumed",
                () -> session.setConsumedEventsOnly(!session.state().consumedEventsOnly().peek()));

        var controls = row(pauseButton, clearButton, hideMoveButton, consumedOnlyButton);
        kindPills = List.of(
                pill(EventRouteKind.POINTER, "Pointer"),
                pill(EventRouteKind.KEY, "Key"),
                pill(EventRouteKind.NAVIGATION, "Nav"),
                pill(EventRouteKind.GAMEPAD, "Gamepad"),
                pill(EventRouteKind.GESTURE, "Gesture"));
        var pillRow = row(kindPills.stream().map(FilterPill::button).toArray(Widget[]::new));
        rows = new EventRows();
        children(controls, pillRow, rows);
        syncControls();
    }

    /// Refreshes active states of capture and filter toggle buttons.
    void syncControls() {
        boolean paused = session.state().eventTracingPaused().peek();
        applyToggle(pauseButton, paused);
        applyToggle(hideMoveButton, session.state().hidePointerMoveHover().peek());
        applyToggle(consumedOnlyButton, session.state().consumedEventsOnly().peek());
        var activeKinds = session.state().eventKindFilters().peek();
        for (var p : kindPills) {
            applyToggle(p.button(), activeKinds.contains(p.kind()));
        }
    }

    /// Marks only the virtualized trace rows dirty for repainting.
    void markRowsDirty() {
        rows.markDirty(DirtyDomain.PAINT);
    }

    /// Resets scroll state after clearing captured traces and repaints.
    void resetAndMarkRowsDirty() {
        rows.resetScroll();
        rows.markDirty(DirtyDomain.PAINT);
    }

    /// Positions the two compact control bars above the full-height virtualized list.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        float width = limits.maxWidth(), height = limits.maxHeight();
        float y = 0;
        for (int i = 0; i < children().size(); i++) {
            var child = children().get(i);
            boolean last = i == children().size() - 1;
            float h = last ? Math.max(0, height - y) : Math.min(28, Math.max(0, height - y));
            cx.layout(child, BoxConstraints.tightFor(width, h), false);
            cx.place(child, 0, y);
            y += h + 4;
        }
        return LayoutMetrics.of(width, height);
    }

    /// Creates a filter pill toggling one {@link EventRouteKind}.
    private FilterPill pill(EventRouteKind kind, String label) {
        var btn = button(label, () -> {
            boolean enabled = session.state().eventKindFilters().peek().contains(kind);
            session.setEventKindFilter(kind, !enabled);
        });
        return new FilterPill(kind, btn);
    }

    /// Creates a compact quiet action button.
    private static ActionButtonWidget button(String label, Runnable action) {
        return ActionButtonWidget.of(label, action).size(ControlSize.S).controlStyle(ControlStyle.QUIET);
    }

    /// Distributes buttons evenly across one horizontal row.
    private static Widget row(Widget... items) {
        for (var item : items) FlexLayoutData.grow(1).applyTo(item);
        return RowWidget.create().gap(2).children(items);
    }

    /// Switches a toggle button between quiet and filled accent style.
    private static void applyToggle(ActionButtonWidget button, boolean active) {
        button.variant(active ? ControlVariant.ACCENT : ControlVariant.PRIMARY)
                .controlStyle(active ? ControlStyle.FILL : ControlStyle.QUIET);
    }

    /// Virtualized, text-cached scrollable list of event traces and expanded hop timelines.
    @NotNullByDefault
    private final class EventRows extends Widget implements OverlayPainter {
        /// Fixed logical row pitch matching the inspector tree and style rows.
        private static final int PITCH = 21;
        /// Horizontal and vertical scroll offsets.
        private float x, y;
        /// Last painted scrollable content extent.
        private float width, height;
        /// Bounded LRU cache of shaped row labels.
        private final LinkedHashMap<String, TextLayoutResult> layouts = new LinkedHashMap<>(64, .75f, true);
        /// Font environment backing {@link #layouts}.
        private @Nullable Environment fonts;

        /// Installs scroll and click handlers without allocating child widgets per trace.
        EventRows() {
            hitTestPolicy(HitTestPolicy.OPAQUE);
            onPointer(EventPhase.AT_TARGET, route -> {
                var e = route.event();
                var box = Objects.requireNonNull(layoutGeometry()).snappedLogicalBounds();
                if (e.action() == PointerAction.SCROLL) {
                    boolean horizontal = (e.modifiersMask() & KeyEvent.SHIFT) != 0 && e.scrollDeltaX() == 0;
                    x = Math.clamp(x + (horizontal ? e.scrollDeltaY() : e.scrollDeltaX()), 0, Math.max(0, width - box.width()));
                    if (!horizontal) y = Math.clamp(y + e.scrollDeltaY(), 0, Math.max(0, height - box.height()));
                    markDirty(DirtyDomain.PAINT);
                    route.preventDefault();
                    route.stopPropagation();
                } else if (e.action() == PointerAction.DOWN) {
                    float localY = e.y() - box.y();
                    if (localY < 0f) return;
                    int index = (int) ((localY + y) / PITCH);
                    var lines = project();
                    if (index >= 0 && index < lines.size()) {
                        var clicked = lines.get(index);
                        if (clicked.hopWidgetId() != null) {
                            session.selectById(clicked.hopWidgetId());
                        } else if (clicked.traceSequence() >= 0) {
                            @Nullable Long expanded = session.state().expandedEventTrace().peek();
                            session.setExpandedEventTrace(
                                    expanded != null && expanded == clicked.traceSequence()
                                            ? null
                                            : clicked.traceSequence());
                        }
                    }
                }
            });
        }

        /// Resets scroll offsets and cached content width.
        void resetScroll() {
            x = 0;
            y = 0;
            width = 0;
        }

        /// Shapes and paints only visible rows plus colored consumer badges.
        @Override
        public void paintOverlay(Canvas canvas, Rect area) {
            var lines = project();
            var palette = Theme.from(environment()).palette();
            var localEnv = environment();
            var fontEnv = localEnv.containsLocal(org.glavo.oruto.core.widgets.TextWidget.FONTS)
                    ? localEnv : session.appRoot().environment();
            if (fonts != fontEnv) {
                layouts.clear();
                fonts = fontEnv;
            }
            height = lines.size() * PITCH;
            y = Math.min(y, Math.max(0, height - area.height()));
            int first = (int) (y / PITCH);
            int visibleRows = Math.max(1, (int) Math.ceil(area.height() / PITCH) + 2);
            int cacheCap = Math.max(256, visibleRows * 2);
            float maxWidth = 0;
            for (int i = first; i < lines.size() && i * PITCH - y < area.height(); i++) {
                var line = lines.get(i);
                @Nullable var layout = layouts.computeIfAbsent(line.text(),
                        label -> DevToolsOverlayPainter.shape(fontEnv, label));
                if (!line.badge().isEmpty()) {
                    layouts.computeIfAbsent(line.badge(), label -> DevToolsOverlayPainter.shape(fontEnv, label));
                }
                while (layouts.size() > cacheCap) layouts.pollFirstEntry();
                if (layout != null) {
                    maxWidth = Math.max(maxWidth, layout.extent().width() + 18 + line.indent());
                }
            }
            width = maxWidth;
            x = Math.min(x, Math.max(0, width - area.width()));
            for (int i = first; i < lines.size() && i * PITCH - y < area.height(); i++) {
                var line = lines.get(i);
                float top = i * PITCH - y;
                if (line.selected()) {
                    canvas.fillRect(new Rect(0, top, area.width(), PITCH), Brush.solid(palette.surfaceSubtle()));
                }
                @Nullable var layout = layouts.get(line.text());
                if (layout != null) {
                    var ink = line.hopWidgetId() != null
                            ? (line.consumed() ? palette.accent() : palette.textSecondary())
                            : (line.consumed() ? palette.textPrimary() : palette.textSecondary());
                    canvas.drawGlyphRuns(layout.glyphRuns(), line.indent() + 6 - x, top + 3, Brush.solid(ink));
                }
                if (!line.badge().isEmpty() && line.badgeColor() != null) {
                    @Nullable var badgeLayout = layouts.get(line.badge());
                    if (badgeLayout != null) {
                        float bw = badgeLayout.extent().width() + 10;
                        float bx = Math.max(6, area.width() - bw - 6);
                        Color bc = line.badgeColor();
                        canvas.fillRoundedRect(RoundedRect.of(bx, top + 2, bw, PITCH - 4, 4),
                                Brush.solid(new Color(bc.space(), bc.c0(), bc.c1(), bc.c2(), 0.18f)));
                        canvas.drawGlyphRuns(badgeLayout.glyphRuns(), bx + 5, top + 3,
                                Brush.solid(line.badgeColor()));
                    }
                }
            }
            if (height > area.height() && area.width() > 3) {
                float fraction = area.height() / height;
                canvas.fillRect(new Rect(area.width() - 3, y * fraction, 3, area.height() * fraction),
                        Brush.solid(palette.borderStrong()));
            }
        }

        /// Flattens filtered event traces and the currently expanded trace's ordered hops into rows.
        private List<EventLine> project() {
            var traces = session.filteredEventTraces();
            var palette = Theme.from(environment()).palette();
            @Nullable Long expanded = session.state().expandedEventTrace().peek();
            @Nullable MountId selectedWidget = session.state().selection().peek();
            if (traces.isEmpty()) {
                return List.of(new EventLine(
                        session.state().eventTracingPaused().peek()
                                ? "Capture paused (no matching events)"
                                : "No captured events yet",
                        "", null, -1, null, 0, false, false));
            }
            var lines = new ArrayList<EventLine>(traces.size() + 8);
            for (var trace : traces) {
                boolean isExpanded = expanded != null && expanded == trace.sequence();
                String prefix = isExpanded ? "▾ " : "▸ ";
                String ts = String.format(Locale.ROOT, "%.1fms", (trace.timestampNanos() % 1_000_000_000L) / 1_000_000d);
                String targetLabel = trace.targetId() == null ? "" : " -> " + shortTargetLabel(trace);
                String text = prefix + "#" + trace.sequence() + " " + ts + " " + trace.kind()
                        + " " + trace.eventSummary() + targetLabel;
                String badge;
                Color badgeColor;
                if (trace.consumed()) {
                    badge = consumerBadge(trace);
                    badgeColor = trace.defaultPrevented() ? palette.accent() : palette.notice();
                } else {
                    badge = "Unhandled";
                    badgeColor = palette.textDisabled();
                }
                lines.add(new EventLine(text, badge, badgeColor, trace.sequence(), null, 0, trace.consumed(), isExpanded));
                if (isExpanded) {
                    for (var hop : trace.hops()) {
                        lines.add(hopLine(trace.sequence(), hop, selectedWidget, palette.accent(), palette.notice()));
                    }
                }
            }
            return lines;
        }

        /// Formats a concise target widget label using the matching hop when available.
        private static String shortTargetLabel(EventRouteTrace trace) {
            @Nullable MountId target = trace.targetId();
            if (target == null) return "";
            for (var hop : trace.hops()) {
                if (hop.widgetId().equals(target)) {
                    return hop.widgetType() + (hop.semanticName() == null ? "" : " \"" + hop.semanticName() + "\"");
                }
            }
            return target.toString();
        }

        /// Formats the colored consumer badge text for a consumed trace.
        private static String consumerBadge(EventRouteTrace trace) {
            @Nullable MountId consumer = trace.consumedByWidgetId();
            if (consumer == null) return "Consumed";
            String who = consumer.toString();
            for (var hop : trace.hops()) {
                if (hop.widgetId().equals(consumer)) {
                    who = hop.widgetType();
                    break;
                }
            }
            return trace.consumedPhase() == null ? who : who + " @ " + trace.consumedPhase();
        }

        /// Projects one ordered dispatch hop row, clickable to select the widget in Inspector.
        private static EventLine hopLine(long seq, EventRouteHop hop, @Nullable MountId selectedWidget,
                                         Color accent, Color notice) {
            var sb = new StringBuilder(64);
            sb.append(hop.observing() ? "OBSERVE" : hop.phase());
            sb.append(' ').append(hop.widgetType());
            if (hop.semanticName() != null) sb.append(" \"").append(hop.semanticName()).append('"');
            if (hop.part() != null) sb.append(" :").append(hop.part().name());
            if (hop.listenerInvoked()) sb.append(" [listener]");
            String badge = "";
            @Nullable Color badgeColor = null;
            if (hop.stoppedHere() && hop.preventedHere()) {
                badge = "STOP+PREVENT";
                badgeColor = accent;
            } else if (hop.stoppedHere()) {
                badge = "STOPPED";
                badgeColor = notice;
            } else if (hop.preventedHere()) {
                badge = "PREVENTED";
                badgeColor = accent;
            } else if (hop.observing()) {
                badge = "OBSERVE";
            }
            boolean isSelected = selectedWidget != null && selectedWidget.equals(hop.widgetId());
            return new EventLine(sb.toString(), badge, badgeColor, seq, hop.widgetId(), 14,
                    hop.stoppedHere() || hop.preventedHere(), isSelected);
        }
    }
}
