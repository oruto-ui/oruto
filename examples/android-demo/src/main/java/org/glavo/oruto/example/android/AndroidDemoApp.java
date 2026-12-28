package org.glavo.oruto.example.android;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.glavo.oruto.app.AppContext;
import org.glavo.oruto.app.AppLaunchConfig;
import org.glavo.oruto.app.OrutoApp;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.animation.SpringSpec;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Switch;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.ScaleGestureRecognizer;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scroll.BouncingScrollPhysics;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.Column;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexItem;
import org.glavo.oruto.core.widgets.MainAxisAlignment;
import org.glavo.oruto.core.widgets.Row;
import org.glavo.oruto.core.widgets.SliverHeader;
import org.glavo.oruto.core.widgets.SliverList;
import org.glavo.oruto.core.widgets.SliverViewport;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.theme.spectrum2.Spectrum2Theme;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.Badge;
import org.glavo.oruto.widgets.Tone;
import org.glavo.oruto.widgets.editor.TextEditor;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Touch-first Oruto showcase runnable both on desktop (phone viewport) and inside an Android APK.
@SuppressWarnings("exports")
@NotNullByDefault
public final class AndroidDemoApp {
    /// Bottom navigation tabs exposed by the mobile showcase.
    public enum DemoTab {
        /// Collapsible header and bouncing sliver feed.
        FEED,
        /// Multi-touch pinch/rotate and spring animation playground.
        GESTURES,
        /// Single-line and multiline text input lifted by safe insets.
        TEXT,
        /// Live renderer backend, resolution, safe insets, and surface generation diagnostics.
        DIAGNOSTICS
    }

    /// Immutable card row rendered in the sliver feed.
    @NotNullByDefault
    private record FeedCard(int id, String title, String detail) {}

    /// Prebuilt dataset of 30 mobile cards.
    private static final @Unmodifiable List<FeedCard> FEED_CARDS = buildCards();
    /// Default phone preview viewport size in logical units.
    private static final Size PHONE_SIZE = new Size(390f, 844f);

    /// Static launcher and builder only.
    private AndroidDemoApp() {}

    /// Launches the mobile demo on desktop or headless CI using phone dimensions.
    public static void main(String[] args) throws IOException {
        OrutoApp.run(launchConfig(args), AndroidDemoApp::buildRoot);
    }

    /// Builds the standard launch configuration shared by desktop, headless, and Android entry points.
    public static AppLaunchConfig launchConfig(String @Unmodifiable [] args) {
        return AppLaunchConfig.builder("Oruto Android Demo", PHONE_SIZE)
                .parseArgs(args)
                .build();
    }

    /// Builds the root safe-area-aware mobile showcase widget tree.
    public static Widget buildRoot(AppContext app) {
        app.theme().set(Spectrum2Theme.light());
        return new DemoShell(app, Signal.of(DemoTab.FEED));
    }

    /// Builds the root widget tree controlled by an externally observable tab signal for tests.
    public static Widget buildRoot(AppContext app, Signal<DemoTab> activeTab) {
        app.theme().set(Spectrum2Theme.light());
        return new DemoShell(app, activeTab);
    }

    /// Generates sample feed items once.
    private static @Unmodifiable List<FeedCard> buildCards() {
        var list = new ArrayList<FeedCard>(30);
        for (int i = 1; i <= 30; i++) {
            list.add(new FeedCard(i, "Card #" + i,
                    "Pure Java 25 layout, shaping, and bouncing sliver scrolling."));
        }
        return List.copyOf(list);
    }

    /// Applies `Environment.SAFE_INSETS` (`x=left, y=top, width=right, height=bottom`) around its child.
    @NotNullByDefault
    private static final class SafeAreaContainer extends ContainerWidget {
        /// Wraps [content] in live safe-area padding.
        SafeAreaContainer(Widget content) {
            children(content);
        }

        /// Measures and offsets the sole child inside the active safe area bounds.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
            Rect insets = environment().get(Environment.SAFE_INSETS);
            float left = Math.max(0f, insets.x());
            float top = Math.max(0f, insets.y());
            float right = Math.max(0f, insets.width());
            float bottom = Math.max(0f, insets.height());
            float horizontal = left + right;
            float vertical = top + bottom;
            var childConstraints = constraints.deflate(horizontal, vertical);
            if (!children().isEmpty()) {
                var child = children().getFirst();
                var metrics = cx.layout(child, childConstraints);
                cx.place(child, left, top);
                var constrained = constraints.constrain(new Size(metrics.width() + horizontal, metrics.height() + vertical));
                return LayoutMetrics.of(constrained.width(), constrained.height());
            }
            var constrained = constraints.constrain(new Size(horizontal, vertical));
            return LayoutMetrics.of(constrained.width(), constrained.height());
        }
    }

    /// Root stateful shell wiring bottom navigation, Back handling, and all four showcase tabs.
    @NotNullByDefault
    private static final class DemoShell extends Component {
        /// Application context providing themes, animations, and Back registration.
        private final AppContext app;
        /// Currently selected navigation tab.
        private final Signal<DemoTab> activeTab;
        /// Cumulative pinch scale displayed on the Gestures tab.
        private final Signal<Float> pinchScale = Signal.of(1f);
        /// Cumulative twist angle in degrees displayed on the Gestures tab.
        private final Signal<Float> pinchAngleDeg = Signal.of(0f);
        /// Whether the spring card is expanded.
        private final Signal<Boolean> springExpanded = Signal.of(false);
        /// Text edited in the single-line input.
        private final Signal<String> singleLineText = Signal.of("Hello Oruto Android");
        /// Feed items signal.
        private final Signal<List<FeedCard>> cards = Signal.of(FEED_CARDS);

        /// Constructs the mobile demo shell.
        DemoShell(AppContext app, Signal<DemoTab> activeTab) {
            this.app = app;
            this.activeTab = activeTab;
            app.setBackHandler(() -> {
                if (activeTab.peek() != DemoTab.FEED) {
                    activeTab.set(DemoTab.FEED);
                    return true;
                }
                return false;
            });
        }

        /// Builds the safe-area shell with content slot and bottom tab bar.
        @Override
        protected Widget build(BuildContext cx) {
            var body = Switch.of(activeTab, selected -> switch (selected) {
                case FEED -> buildFeedTab();
                case GESTURES -> buildGesturesTab();
                case TEXT -> buildTextTab();
                case DIAGNOSTICS -> buildDiagnosticsTab();
            });
            FlexItem.grow(1f).applyTo(body);

            var navBar = Row.create()
                    .gap(6f)
                    .mainAxisAlignment(MainAxisAlignment.SPACE_BETWEEN)
                    .crossAxisAlignment(CrossAxisAlignment.CENTER)
                    .style(s -> s.paddingInline(8f).paddingBlock(8f).background(Color.argb8(0xFFF3F4F6)))
                    .children(
                            tabButton("Feed", DemoTab.FEED),
                            tabButton("Gestures", DemoTab.GESTURES),
                            tabButton("Text", DemoTab.TEXT),
                            tabButton("Diag", DemoTab.DIAGNOSTICS));

            var layout = Column.create()
                    .crossAxisAlignment(CrossAxisAlignment.STRETCH)
                    .children(body, navBar);
            return new SafeAreaContainer(layout);
        }

        /// Builds one bottom tab button.
        private Widget tabButton(String label, DemoTab target) {
            var btn = ActionButton.of(label, () -> activeTab.set(target));
            FlexItem.grow(1f).applyTo(btn);
            return btn;
        }

        /// Tab 1: collapsible floating header over a bouncing virtualized sliver feed.
        private Widget buildFeedTab() {
            var header = Box.create()
                    .style(s -> s.paddingInline(16f).paddingBlock(12f).background(Color.argb8(0xFF1D4ED8)))
                    .children(TextWidget.of("Oruto Feed")
                            .style(s -> s.fontSize(20f).foreground(Color.WHITE)));
            return SliverViewport.vertical()
                    .physics(BouncingScrollPhysics.INSTANCE)
                    .slivers(
                            SliverHeader.floating(header, 52f, 108f, true, true),
                            SliverList.of(cards, FeedCard::id, (item, index) -> Box.create()
                                    .style(s -> s.paddingInline(16f).paddingBlock(10f)
                                            .background(Color.WHITE))
                                    .children(Column.create().gap(4f).children(
                                            TextWidget.bind(() -> item.get().title())
                                                    .style(s -> s.fontSize(16f).foreground(Color.argb8(0xFF111827))),
                                            TextWidget.bind(() -> item.get().detail())
                                                    .style(s -> s.fontSize(13f).foreground(Color.argb8(0xFF4B5563))))),
                                    76f));
        }

        /// Tab 2: two-finger pinch/rotate area and interruptible spring-animated card.
        private Widget buildGesturesTab() {
            var recognizer = ScaleGestureRecognizer.builder()
                    .onUpdate(update -> {
                        pinchScale.set(update.scale());
                        pinchAngleDeg.set((float) Math.toDegrees(update.rotationRadians()));
                    })
                    .build();

            var playground = Box.create()
                    .height(260f)
                    .style(s -> s.paddingInline(16f).paddingBlock(16f).background(Color.argb8(0xFFEFF6FF)))
                    .children(Column.create().gap(8f).children(
                            TextWidget.of("Pinch & Rotate Playground").style(s -> s.fontSize(18f)),
                            TextWidget.bind(() -> String.format(Locale.ROOT,
                                    "Scale: %.2fx  Rotation: %.1f deg",
                                    pinchScale.get(), pinchAngleDeg.get()))))
                    .addGestureRecognizer(recognizer);

            var springCard = Box.create()
                    .height(100f)
                    .style(s -> s.paddingInline(16f).paddingBlock(14f).background(Color.argb8(0xFFDBEAFE)))
                    .children(TextWidget.bind(() -> springExpanded.get()
                            ? "Expanded (Spring BOUNCY)" : "Compact (Tap to expand)"));
            var toggle = ActionButton.of("Toggle Spring Card", () -> app.withAnimation(SpringSpec.BOUNCY, () -> {
                boolean next = !springExpanded.peek();
                springExpanded.set(next);
                springCard.height(next ? 180f : 100f);
            }));
            return Column.create().gap(12f)
                    .style(s -> s.paddingInline(16f).paddingBlock(16f))
                    .children(playground, toggle, springCard);
        }

        /// Tab 3: single-line `TextInput` and multiline `TextEditor`.
        private Widget buildTextTab() {
            var single = TextInput.controlled(singleLineText, singleLineText::set)
                    .placeholder("Type single-line text");
            var editor = TextEditor.of("Oruto Android IME\nTry composing CJK text here.")
                    .placeholder("Multiline notes");
            FlexItem.grow(1f).applyTo(editor);
            return Column.create().gap(12f)
                    .style(s -> s.paddingInline(16f).paddingBlock(16f))
                    .children(
                            TextWidget.of("Text & CJK IME").style(s -> s.fontSize(18f)),
                            single,
                            TextWidget.bind(() -> "Characters: " + singleLineText.get().length()),
                            editor);
        }

        /// Tab 4: live renderer backend, resolution, safe insets, and surface generation diagnostics.
        private Widget buildDiagnosticsTab() {
            var backendBadge = Badge.bind(() -> app.activeBackendLabel().get(), Tone.POSITIVE);
            var surfaceInfo = TextWidget.bind(() -> {
                var surface = app.primaryWindow().surface();
                var metrics = surface.metrics();
                var insets = metrics.safeInsets();
                return String.format(Locale.ROOT,
                        "Logical: %.0fx%.0f | Physical: %dx%d | Scale: %.2fx | Gen: %d | Insets: L=%.0f T=%.0f R=%.0f B=%.0f",
                        metrics.logicalSize().width(), metrics.logicalSize().height(),
                        metrics.physicalSize().width(), metrics.physicalSize().height(),
                        metrics.scaleFactor(), surface.surfaceGeneration(),
                        insets.x(), insets.y(), insets.width(), insets.height());
            });
            return Column.create().gap(12f)
                    .style(s -> s.paddingInline(16f).paddingBlock(16f))
                    .children(
                            TextWidget.of("Live GPU & Surface Diagnostics").style(s -> s.fontSize(18f)),
                            Row.create().gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                                    .children(TextWidget.of("Backend:"), backendBadge),
                            surfaceInfo);
        }
    }
}
