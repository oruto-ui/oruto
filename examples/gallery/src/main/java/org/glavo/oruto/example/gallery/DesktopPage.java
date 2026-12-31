package org.glavo.oruto.example.gallery;

import java.util.List;
import java.util.function.Function;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BorderWidth;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.widgets.AdaptivePair;
import org.glavo.oruto.core.widgets.Alignment;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.EnvironmentScope;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.ResponsiveGrid;
import org.glavo.oruto.core.widgets.Stack;
import org.glavo.oruto.core.widgets.Switch;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.spi.controller.ControllerInfo;
import org.glavo.oruto.spi.host.DisplayInfo;
import org.glavo.oruto.spi.surface.WindowBackdrop;
import org.glavo.oruto.spi.surface.WindowBackdropCapability;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.ComboBox;
import org.glavo.oruto.widgets.ToggleSwitch;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Desktop shell, window backdrop materials, telemetry, screen capture, monitor topology, and gamepads page.
@NotNullByDefault
final class DesktopPage {
    /// Utility container only.
    private DesktopPage() {}

    /// Builds the embedded desktop integration panel inside Hybrid & Platform.
    static WidgetSpec embed(GalleryState state, CaptureUtility utility, WindowSurface window) {
        var telemetryCard = backdropAndTelemetryCard(state, utility, window);
        var bottomRow = AdaptivePair.of(740f,
                captureCard(state, utility), displaysCard(state, utility)).gap(16f);

        return Flex.block(telemetryCard, bottomRow)
                .gap(14f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH);
    }

    /// Card combining OS WindowBackdrop material selection, live KPI telemetry, and shell/gamepad actions.
    private static WidgetSpec backdropAndTelemetryCard(GalleryState state, CaptureUtility utility, WindowSurface window) {
        var m = state.messages();
        @Nullable var backdrop = window.queryCapability(WindowBackdropCapability.class);
        boolean supported = false;
        if (backdrop != null) {
            for (var material : WindowBackdrop.values()) {
                if (material != WindowBackdrop.NONE && backdrop.isBackdropSupported(material)) {
                    supported = true;
                    break;
                }
            }
        }
        var status = Signal.of(supported ? m.dkSupported() : m.dkUnavailable());
        var selected = Signal.of(backdrop == null ? WindowBackdrop.NONE : backdrop.backdrop());
        Function<WindowBackdrop, String> label = value -> switch (value) {
            case NONE -> m.dkNone();
            case MICA -> m.dkMica();
            case MICA_ALT -> m.dkMicaAlt();
            case ACRYLIC -> m.dkAcrylic();
            case LIQUID_GLASS -> m.dkLiquidGlass();
        };
        var selector = ComboBox.controlled(List.of(WindowBackdrop.values()), label, selected, value -> {
            if (backdrop != null && backdrop.setBackdrop(value)) {
                selected.set(value);
                status.set(m.dkActiveBackdrop(label.apply(value)));
            } else {
                status.set(m.dkMatUnavailable());
            }
        }).disabled(!supported);

        var backdropRow = Flex.inline(
                Flex.grow(1f, GalleryComponents.fieldLabel(state.theme, m.dkBackdropLabel())),
                GalleryComponents.badge(status::get, supported
                        ? GalleryComponents.Tone.POSITIVE : GalleryComponents.Tone.NEUTRAL),
                selector)
                .gap(12f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER);

        var kpis = ResponsiveGrid.of(160f,
                GalleryComponents.kpiTile(state.theme, m.dkPower(), utility::describePower),
                GalleryComponents.kpiTile(state.theme, m.dkClipboard(), () -> String.valueOf(utility.clipboardCount().get())),
                GalleryComponents.kpiTile(state.theme, m.dkControllers(), () -> String.valueOf(utility.controllers().get().size())),
                GalleryComponents.kpiTile(state.theme, m.dkInput(), () -> switch (utility.inputMode().get()) {
                    case MOUSE_KEYBOARD -> m.dkMouse();
                    case GAMEPAD -> m.dkPad();
                    case TOUCH -> m.dkTouch();
                }))
                .gap(10f).uniformRowHeight(false);

        var actions = Flex.inline(
                ActionButton.of(m.dkDocs(), utility::openDocs)
                        .size(ControlSize.S).variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE)
                        .disabled(!utility.supportsLaunch()),
                ActionButton.of(m.dkReveal(), utility::revealWorkingDir)
                        .size(ControlSize.S).variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE)
                        .disabled(!utility.supportsLaunch()),
                Switch.of(utility.controllers(), devices -> {
                    var pad = devices.stream().filter(ControllerInfo::hasRumble).findFirst();
                    return ActionButton.of(m.dkRumble(), () -> pad.ifPresent(utility::testRumble))
                            .size(ControlSize.S).variant(ControlVariant.ACCENT).controlStyle(ControlStyle.OUTLINE)
                            .disabled(pad.isEmpty());
                }))
                .gap(8f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER);

        return GalleryComponents.surfaceCard(
                Flex.block(
                        GalleryComponents.sectionHeader(state.theme, m.dkBackdropTitle(), null, null),
                        backdropRow,
                        kpis,
                        actions)
                        .gap(14f)
                        .crossAxisAlignment(CrossAxisAlignment.STRETCH));
    }

    /// Card hosting in-memory region capture, vector highlight toggle, PNG copy, and floating pin window.
    private static WidgetSpec captureCard(GalleryState state, CaptureUtility utility) {
        var m = state.messages();
        var badge = Switch.of(utility.hasSnapshot(), ready -> GalleryComponents.staticBadge(
                ready ? m.dkReady() : m.dkEmpty(),
                ready ? GalleryComponents.Tone.POSITIVE : GalleryComponents.Tone.NEUTRAL));

        var preview = Switch.of(Signal.computed(() -> {
            var id = utility.currentSnapshotId().get();
            boolean hl = utility.marked().get();
            return (id == null ? "none" : id.value()) + ":" + hl;
        }), ignored -> {
            @Nullable var id = utility.currentSnapshotId().peek();
            if (id == null) {
                return Box.of(
                        Stack.of(
                                Flex.block(
                                        GalleryComponents.text(state.theme, m.dkEmptyTitle(), 13f, 600, false),
                                        GalleryComponents.text(state.theme, m.dkEmptyDetails(), 11.5f, 400, true))
                                        .gap(4f)
                                        .crossAxisAlignment(CrossAxisAlignment.CENTER))
                                .alignment(Alignment.CENTER))
                        .size(320f, 200f)
                        .cornerRadius(10f)
                        .borderWidth(BorderWidth.dp(1f))
                        .background(Signal.computed(() -> Brush.solid(state.theme.get().palette().surfaceSubtle())))
                        .borderColor(Signal.computed(() -> state.theme.get().palette().border()));
            }
            WidgetSpec picture = () -> new CaptureUtility.Picture(id, utility.marked().peek());
            return Box.of(picture).size(320f, 200f).clipContent(true).cornerRadius(10f);
        });

        var actions = Flex.inline(
                ActionButton.of(m.dkCaptureBtn(), utility::capture)
                        .size(ControlSize.S).variant(ControlVariant.ACCENT).controlStyle(ControlStyle.FILL)
                        .disabled(!utility.supportsCapture()),
                ActionButton.of(m.dkCopyPng(), utility::copy)
                        .size(ControlSize.S).variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE)
                        .disabled(!utility.supportsCapture()),
                ActionButton.of(m.dkPin(), utility::pin)
                        .size(ControlSize.S).variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE)
                        .disabled(!utility.supportsCapture()))
                .gap(8f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER);

        return GalleryComponents.surfaceCard(
                Flex.block(
                        GalleryComponents.sectionHeader(state.theme, m.dkCaptureTitle(), null, badge),
                        EnvironmentScope.with(Environment.WRITING_MODE, WritingMode.HORIZONTAL_TB, preview),
                        ToggleSwitch.controlled(m.dkHighlight(), utility.marked(), utility.marked()::set)
                                .disabled(!utility.supportsCapture()),
                        actions,
                        GalleryComponents.boundText(state.theme,
                                utility.supportsCapture() ? utility::status : m::dkNoCapture, 12f, 400, true).maxLines(2))
                        .gap(12f)
                        .crossAxisAlignment(CrossAxisAlignment.STRETCH));
    }

    /// Card visualizing multi-monitor bounds proportionally alongside tray hibernation and global hotkey controls.
    private static WidgetSpec displaysCard(GalleryState state, CaptureUtility utility) {
        var m = state.messages();
        WidgetSpec canvas = () -> new MonitorTopologyCanvas(utility);
        var actions = Flex.inline(
                ActionButton.of(m.dkHideTray(), utility::hideToTray)
                        .size(ControlSize.S).variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE)
                        .disabled(!utility.supportsTray()),
                ActionButton.of(m.dkToggleHotkey(), utility::toggleShortcut)
                        .size(ControlSize.S).variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE)
                        .disabled(!utility.supportsShortcuts()))
                .gap(8f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER);

        return GalleryComponents.surfaceCard(
                Flex.block(
                        GalleryComponents.sectionHeader(state.theme, m.dkDisplaysTitle(), null, null),
                        EnvironmentScope.with(Environment.WRITING_MODE, WritingMode.HORIZONTAL_TB, canvas),
                        GalleryComponents.subtlePanel(state.theme,
                                GalleryComponents.boundText(state.theme, utility::describeMonitors, 12f, 400, false).maxLines(4)),
                        actions)
                        .gap(12f)
                        .crossAxisAlignment(CrossAxisAlignment.STRETCH));
    }

    /// Proportional multi-monitor layout visualizer derived from DisplayTopologyCapability bounds.
    @NotNullByDefault
    private static final class MonitorTopologyCanvas extends Widget implements OverlayPainter {
        /// Host utility exposing live connected displays.
        private final CaptureUtility utility;

        /// Creates the visualizer bound to live display state.
        MonitorTopologyCanvas(CaptureUtility utility) {
            this.utility = utility;
            focusable(false);
        }

        /// Subscribes to display topology and theme updates.
        @Override
        protected void onMount() {
            super.onMount();
            watchPaint(() -> {
                utility.monitors().get();
                Theme.from(environment());
            });
        }

        /// Reserves full card width at 140px height.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 340f;
            var size = limits.constrain(new Size(w, 140f));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Maps display bounding union into the panel and paints crisp monitor rectangles.
        @Override
        public void paintOverlay(Canvas canvas, Rect area) {
            float w = area.width();
            float h = area.height();
            if (w < 40f || h < 40f) return;
            var p = Theme.from(environment()).palette();
            var bg = RoundedRect.of(0f, 0f, w, h, 10f);
            canvas.fillRoundedRect(bg, Brush.solid(p.surfaceSubtle()));
            canvas.strokeRoundedRect(bg, 1f, Brush.solid(p.borderSubtle()));

            var displays = utility.monitors().peek();
            if (displays.isEmpty()) {
                canvas.strokeRoundedRect(RoundedRect.of(w * 0.30f, h * 0.25f, w * 0.40f, h * 0.50f, 8f),
                        1.5f, Brush.solid(p.border()));
                return;
            }
            float minX = Float.POSITIVE_INFINITY, minY = Float.POSITIVE_INFINITY;
            float maxX = Float.NEGATIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY;
            for (DisplayInfo d : displays) {
                var r = d.logicalBounds();
                minX = Math.min(minX, r.x());
                minY = Math.min(minY, r.y());
                maxX = Math.max(maxX, r.maxX());
                maxY = Math.max(maxY, r.maxY());
            }
            float spanW = Math.max(1f, maxX - minX);
            float spanH = Math.max(1f, maxY - minY);
            float pad = 16f;
            float scale = Math.min((w - pad * 2f) / spanW, (h - pad * 2f) / spanH);
            float ox = (w - spanW * scale) / 2f;
            float oy = (h - spanH * scale) / 2f;

            for (DisplayInfo d : displays) {
                var r = d.logicalBounds();
                var rect = RoundedRect.of(
                        ox + (r.x() - minX) * scale,
                        oy + (r.y() - minY) * scale,
                        Math.max(12f, r.width() * scale - 2f),
                        Math.max(12f, r.height() * scale - 2f),
                        6f);
                canvas.fillRoundedRect(rect, Brush.solid(d.primary() ? p.selectionFill() : p.surface()));
                canvas.strokeRoundedRect(rect, d.primary() ? 2f : 1f,
                        Brush.solid(d.primary() ? p.accent() : p.borderStrong()));
                // Small stand indicator at bottom edge.
                float cx = rect.bounds().x() + rect.bounds().width() / 2f;
                canvas.fillRect(new Rect(cx - 8f, rect.bounds().y() + rect.bounds().height() - 4f, 16f, 2f),
                        Brush.solid(d.primary() ? p.accent() : p.border()));
            }
        }
    }
}
