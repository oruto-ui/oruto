package org.glavo.oruto.example.tui;

import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Control;
import org.glavo.oruto.core.control.ControlBehavior;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.FlexLayoutData;
import org.glavo.oruto.core.widgets.RowWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.core.widgets.VirtualListWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.scene.Stroke;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceKey;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.text.FontEntry;
import org.glavo.oruto.text.FontFallbackChain;
import org.glavo.oruto.tui.TUIFont;
import org.glavo.oruto.tui.TUIMetrics;
import org.glavo.oruto.tui.TUIPlatformHost;
import org.glavo.oruto.tui.TUISurfacePresenter;
import org.glavo.oruto.tui.spi.TerminalSize;
import org.glavo.oruto.tui.theme.TUIThemes;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.CheckState;
import org.glavo.oruto.widgets.CheckboxWidget;
import org.glavo.oruto.widgets.ProgressBarWidget;
import org.glavo.oruto.widgets.SliderWidget;
import org.glavo.oruto.widgets.TabItem;
import org.glavo.oruto.widgets.TabsWidget;
import org.glavo.oruto.widgets.TextFieldWidget;
import org.glavo.oruto.widgets.ToggleSwitchWidget;
import org.glavo.oruto.theme.Theme;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;

/// Interactive terminal UI showcase demonstrating tabs, lookless skins, virtual scrolling,
/// Braille vector paths, keyboard navigation, and SGR 1006 mouse interaction.
@NotNullByDefault
public final class TUIShowcaseMain {
    /// Static application entry point.
    private TUIShowcaseMain() {}

    /// Launches the showcase on the highest-priority supported terminal transport.
    public static void main(String[] args) {
        var fontId = new FontResourceId(1L);
        var fontChain = FontFallbackChain.of(new FontEntry(fontId, TUIFont.defaultFace()));
        var tracker = new ResourceLifecycleTracker();
        tracker.registerBorrowed(ResourceKey.of(fontId), () -> {});
        tracker.pin(ResourceKey.of(fontId));

        try (var host = TUIPlatformHost.openDefault(new TerminalSize(80, 24))) {
            var window = host.createWindow(new WindowDescriptor(
                    "Oruto TUI Showcase", TUIMetrics.logicalSize(host.transport().size()), true, false));
            var presenter = new TUISurfacePresenter(host.transport(), id -> TUIFont.defaultFace());
            try (var session = new WindowHostSession(host, window, new UIRuntime(), presenter,
                    tracker, RenderThreadingMode.INLINE)) {
                var theme = TUIThemes.dark();
                session.setBackgroundColor(theme.palette().canvas());
                session.setCloseHandler(() -> host.eventLoop().requestExit());

                var env = theme.environment()
                        .with(TextWidget.FONTS, fontChain);
                session.mount(buildApp(theme), env);
                host.eventLoop().runLoop();
            }
        }
    }

    /// Constructs the showcase widget tree shared by interactive runs and diagnostics.
    public static Widget buildApp(Theme theme) {
        var status = Signal.of("Ready - Use Tab/Arrows/Enter/Space/Mouse, Ctrl+C to exit");
        var clicks = Signal.of(0);
        var featureFlag = Signal.of(CheckState.UNCHECKED);
        var darkAccent = Signal.ofBoolean(true);
        var sliderVal = Signal.of(65.0);
        var progress = Signal.ofFloat(0.65f);
        var nameInput = Signal.of("Oruto TUI");
        var logs = Signal.of(initialLogs());

        Runnable appendLog = () -> {
            var copy = new ArrayList<>(logs.peek());
            copy.add("#" + (copy.size() + 1) + " Action clicked (total=" + clicks.peek() + ")");
            logs.set(List.copyOf(copy));
        };

        var header = BoxWidget.create()
                .style(s -> s.paddingInline(8).paddingBlock(0)
                        .bg(theme.palette().surfaceElevated())
                        .foreground(theme.palette().accent()))
                .child(TextWidget.of("Oruto TUI Showcase  |  Pure-Java ANSI/VT Engine"));

        Widget overview = ColumnWidget.create()
                .style(s -> s.paddingInline(8).paddingBlock(8).gap(8))
                .children(
                        TextWidget.bind(() -> "Hello, " + nameInput.get() + " | Clicks: " + clicks.get()),
                        TextWidget.of("Braille Sparkline (Path -> 2x4 Sub-Cell Grid):"),
                        new SparklineControl(theme),
                        ProgressBarWidget.controlled(progress),
                        TextWidget.bind(status::get));

        Widget controls = ColumnWidget.create()
                .style(s -> s.paddingInline(8).paddingBlock(8).gap(8))
                .children(
                        RowWidget.create().style(s -> s.gap(16)).children(
                                ActionButtonWidget.of("Trigger", () -> {
                                    clicks.set(clicks.peek() + 1);
                                    status.set("Triggered action #" + clicks.peek());
                                    appendLog.run();
                                }),
                                ActionButtonWidget.of("Reset", () -> {
                                    clicks.set(0);
                                    sliderVal.set(50.0);
                                    progress.set(0.5f);
                                    status.set("Counters reset");
                                })),
                        CheckboxWidget.controlled("Enable telemetry", featureFlag, next -> {
                            featureFlag.set(next);
                            status.set("Telemetry: " + next);
                        }),
                        ToggleSwitchWidget.controlled("Live mode", darkAccent, next -> {
                            darkAccent.set(next);
                            status.set("Live mode: " + (next ? "ON" : "OFF"));
                        }),
                        SliderWidget.controlled(0, 100, 5, sliderVal, next -> {
                            sliderVal.set(next);
                            progress.set((float) (next / 100.0));
                            status.set("Level: " + Math.round(next) + "%");
                        }),
                        TextFieldWidget.controlled(nameInput, val -> nameInput.set(val)).placeholder("Enter name"));

        Widget logPane = ColumnWidget.create()
                .style(s -> s.paddingInline(8).paddingBlock(8).gap(4))
                .children(
                        TextWidget.of("Event Log (Scrollable VirtualList):"),
                        FlexLayoutData.grow(1).applyTo(VirtualListWidget.of(
                                logs,
                                entry -> entry,
                                (item, idx) -> TextWidget.bind(item::get),
                                TUIMetrics.CELL_HEIGHT_PX)));

        var tabs = TabsWidget.of(List.of(
                TabItem.of("overview", "Overview", () -> overview),
                TabItem.of("controls", "Controls", () -> controls),
                TabItem.of("logs", "Logs", () -> logPane)), "overview");

        return ColumnWidget.create()
                .style(s -> s.bg(theme.palette().canvas()).fontSize(TUIMetrics.CELL_HEIGHT_PX))
                .children(header, FlexLayoutData.grow(1).applyTo(tabs));
    }

    /// Generates initial log lines for the virtualized log viewer.
    private static List<String> initialLogs() {
        var list = new ArrayList<String>(40);
        for (int i = 1; i <= 40; i++) {
            list.add(String.format("%02d [INFO] Terminal cell frame subsystem ready", i));
        }
        return List.copyOf(list);
    }

    /// Minimal custom control rendering a smooth waveform path using 2x4 Braille super-resolution.
    @NotNullByDefault
    private static final class SparklineControl extends Control<SparklineControl, ControlBehavior<SparklineControl>> {
        /// Precomputed normalized sine waveform.
        private static final float[] SAMPLES = {
                0.5f, 0.8f, 0.95f, 0.7f, 0.35f, 0.1f, 0.25f, 0.6f, 0.9f, 0.85f, 0.4f, 0.15f, 0.55f, 0.75f
        };

        /// Creates a sparkline styled with {@code theme}.
        SparklineControl(Theme theme) {
            super(new PassiveBehavior(), new SparklineSkin(theme));
            focusable(false);
            style(s -> s.foreground(theme.palette().positive()));
        }

        /// No-op behavior for non-interactive sparkline.
        @NotNullByDefault
        private static final class PassiveBehavior implements ControlBehavior<SparklineControl> {}

        /// Strokes the polyline path inside its allocated terminal cell band.
        @NotNullByDefault
        private static final class SparklineSkin implements ControlSkin<SparklineControl> {
            /// Theme supplying accent stroke color.
            private final Theme theme;

            /// Stores the active theme.
            SparklineSkin(Theme theme) {
                this.theme = theme;
            }

            @Override
            public LayoutMetrics measure(SparklineControl control, LayoutContext cx, BoxConstraints limits) {
                Size size = limits.constrain(new Size(48 * TUIMetrics.CELL_WIDTH_PX, 4 * TUIMetrics.CELL_HEIGHT_PX));
                return LayoutMetrics.of(size.width(), size.height());
            }

            @Override
            public void paint(SparklineControl control, Canvas canvas, Rect bounds, float scale) {
                if (bounds.isEmpty()) return;
                canvas.strokeRoundedRect(RoundedRect.of(bounds.x(), bounds.y(), bounds.width(), bounds.height(), 4f),
                        1f, Brush.solid(theme.palette().border()));
                var path = Path.builder();
                float innerX = bounds.x() + TUIMetrics.CELL_WIDTH_PX;
                float innerY = bounds.y() + TUIMetrics.CELL_HEIGHT_PX * 0.5f;
                float innerW = Math.max(1f, bounds.width() - 2 * TUIMetrics.CELL_WIDTH_PX);
                float innerH = Math.max(1f, bounds.height() - TUIMetrics.CELL_HEIGHT_PX);
                for (int i = 0; i < SAMPLES.length; i++) {
                    float px = innerX + innerW * i / (SAMPLES.length - 1);
                    float py = innerY + innerH * (1f - SAMPLES[i]);
                    if (i == 0) path.moveTo(px, py);
                    else path.lineTo(px, py);
                }
                canvas.strokePath(path.build(), Stroke.width(1.5f),
                        Brush.solid(control.presented(StyleKey.FOREGROUND)));
            }
        }
    }
}
