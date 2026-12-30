package org.glavo.oruto.example.android;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.glavo.oruto.app.AppContext;
import org.glavo.oruto.app.AppLaunchConfig;
import org.glavo.oruto.app.OrutoApp;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.animation.SpringSpec;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.SwitchWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.ScaleGestureRecognizer;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scroll.BouncingScrollPhysics;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexItemWidget;
import org.glavo.oruto.core.widgets.RowWidget;
import org.glavo.oruto.core.widgets.SliverHeader;
import org.glavo.oruto.core.widgets.SliverList;
import org.glavo.oruto.core.widgets.SliverViewport;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.theme.material3.Material3Theme;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.theme.material3.component.M3AdaptiveNavigationScaffold;
import org.glavo.oruto.theme.material3.component.M3BottomSheet;
import org.glavo.oruto.theme.material3.component.M3Card;
import org.glavo.oruto.theme.material3.component.M3Fab;
import org.glavo.oruto.theme.material3.component.M3ListItem;
import org.glavo.oruto.theme.material3.component.M3NavigationItem;
import org.glavo.oruto.theme.material3.component.M3TopAppBar;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.BadgeWidget;
import org.glavo.oruto.widgets.Tone;
import org.glavo.oruto.widgets.editor.TextEditorWidget;
import org.glavo.oruto.theme.ThemeAppearance;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Touch-first Material Design 3 Oruto showcase runnable both on desktop (phone viewport) and inside an Android APK.
@NotNullByDefault
public final class AndroidDemoApp {
    /// Navigation destinations exposed by the mobile showcase.
    public enum DemoTab {
        /// Collapsible header and bouncing sliver feed.
        FEED,
        /// Multi-touch pinch/rotate and spring animation playground.
        GESTURES,
        /// Single-line and multiline text input lifted by safe insets.
        TEXT,
        /// Live renderer backend, resolution, safe insets, surface generation, and MD3 seed diagnostics.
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

    /// Builds the root Material 3 mobile showcase widget tree.
    public static Widget buildRoot(AppContext app) {
        return buildRoot(app, Signal.of(DemoTab.FEED));
    }

    /// Builds the root widget tree controlled by an externally observable tab signal for tests.
    public static Widget buildRoot(AppContext app, Signal<DemoTab> activeTab) {
        app.theme().set(Material3Theme.light());
        return new DemoShell(app, activeTab);
    }

    /// Generates sample feed items once.
    private static @Unmodifiable List<FeedCard> buildCards() {
        var list = new ArrayList<FeedCard>(30);
        for (int i = 1; i <= 30; i++) {
            list.add(new FeedCard(i, "Card #" + i,
                    "Material 3 dynamic color, shaping, and bouncing sliver scrolling."));
        }
        return List.copyOf(list);
    }

    /// Formats a color as `#RRGGBB` hex string for diagnostics.
    private static String formatHex(Color color) {
        return String.format(Locale.ROOT, "#%06X", color.toARGB8() & 0x00FFFFFF);
    }

    /// Full-bleed container layering the adaptive navigation scaffold beneath the modal quick-actions sheet.
    @NotNullByDefault
    private static final class OverlayStack extends ContainerWidget {
        /// Base adaptive scaffold.
        private final Widget base;
        /// Modal bottom sheet overlay.
        private final Widget overlay;

        /// Constructs the layered stack.
        OverlayStack(Widget base, Widget overlay) {
            this.base = base;
            this.overlay = overlay;
            children(base, overlay);
        }

        /// Measures and stacks both children full-bleed inside the viewport constraints.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var baseMetrics = cx.layout(base, limits, false);
            cx.place(base, 0f, 0f);
            cx.layout(overlay, new BoxConstraints(baseMetrics.width(), baseMetrics.width(),
                    baseMetrics.height(), baseMetrics.height()), false);
            cx.place(overlay, 0f, 0f);
            var size = limits.constrain(new Size(baseMetrics.width(), baseMetrics.height()));
            return LayoutMetrics.of(size.width(), size.height());
        }
    }

    /// Root stateful shell wiring adaptive MD3 navigation, modal bottom sheet, dynamic accent sync, and Back handling.
    @NotNullByDefault
    private static final class DemoShell extends Component {
        /// Application context providing themes, animations, and Back registration.
        private final AppContext app;
        /// Currently selected navigation tab.
        private final Signal<DemoTab> activeTab;
        /// Active detent for the quick-actions modal bottom sheet.
        private final Signal<M3BottomSheet.Detent> sheetDetent = Signal.of(M3BottomSheet.Detent.HIDDEN);
        /// Cumulative pinch scale displayed on the Gestures tab.
        private final Signal<Float> pinchScale = Signal.of(1f);
        /// Cumulative twist angle in degrees displayed on the Gestures tab.
        private final Signal<Float> pinchAngleDeg = Signal.of(0f);
        /// Whether the spring card is expanded.
        private final Signal<Boolean> springExpanded = Signal.of(false);
        /// Text edited in the single-line input.
        private final Signal<String> singleLineText = Signal.of("Hello Oruto Material 3");
        /// Feed items signal.
        private final Signal<List<FeedCard>> cards = Signal.of(FEED_CARDS);
        /// Retained quick-actions bottom sheet for system Back dismissal.
        private @Nullable M3BottomSheet quickSheet;

        /// Constructs the mobile demo shell.
        DemoShell(AppContext app, Signal<DemoTab> activeTab) {
            this.app = app;
            this.activeTab = activeTab;
            app.setBackHandler(() -> {
                if (quickSheet != null && quickSheet.handleBack()) {
                    return true;
                }
                if (activeTab.peek() != DemoTab.FEED) {
                    activeTab.set(DemoTab.FEED);
                    return true;
                }
                return false;
            });
        }

        /// Builds the adaptive Material 3 scaffold overlaid with a gesture-driven quick-actions bottom sheet.
        @Override
        protected Widget build(BuildContext cx) {
            var guard = mountGuard();
            cx.scope().effect(() -> {
                @Nullable Color accent = environment().get(Environment.SYSTEM_ACCENT_COLOR);
                if (accent == null) {
                    accent = environment().get(Environment.SYSTEM_APPEARANCE).accentColor();
                }
                var desiredSeed = accent != null ? accent : Material3Theme.DEFAULT_SEED;
                var current = app.theme().peek();
                var tokens = current.extension(Material3Tokens.class);
                if (tokens != null && tokens.seedColor().toARGB8() == desiredSeed.toARGB8()) {
                    return;
                }
                var appearance = current.appearance();
                cx.runtime().scheduleAfterCommit(() -> {
                    if (guard.isAlive()) {
                        app.theme().set(Material3Theme.of(appearance, desiredSeed,
                                tokens != null ? tokens.variant() : org.glavo.oruto.theme.material3.color.Material3SchemeVariant.TONAL_SPOT,
                                tokens != null ? tokens.contrastLevel() : 0.0,
                                tokens != null ? tokens.motion() : org.glavo.oruto.theme.material3.Material3MotionScheme.STANDARD,
                                current.density()));
                    }
                });
            });
            ReadableSignal<String> selectedId = Signal.computed(() -> activeTab.get().name());
            var scaffold = new M3AdaptiveNavigationScaffold(
                    DemoShell::buildNavItems,
                    selectedId,
                    id -> activeTab.set(DemoTab.valueOf(id)),
                    () -> SwitchWidget.of(activeTab, selected -> switch (selected) {
                        case FEED -> buildFeedTab();
                        case GESTURES -> buildGesturesTab();
                        case TEXT -> buildTextTab();
                        case DIAGNOSTICS -> buildDiagnosticsTab();
                    }))
                    .topBar(() -> M3TopAppBar.of("Oruto Material 3"))
                    .fab(() -> M3Fab.of(
                            TextWidget.of("+").style(s -> s.fontSize(22f).fontWeight(500)
                                    .bind(StyleKey.FOREGROUND, () -> Material3Tokens.from(environment()).colors().onPrimaryContainer())),
                            "Quick actions",
                            () -> sheetDetent.set(M3BottomSheet.Detent.PARTIAL)));

            quickSheet = M3BottomSheet.modal(buildQuickSheetContent(), sheetDetent, sheetDetent::set);
            return new OverlayStack(scaffold, quickSheet);
        }

        /// Builds the four fresh destination items per adaptive layout branch.
        private static List<M3NavigationItem> buildNavItems() {
            return List.of(
                    M3NavigationItem.of(DemoTab.FEED.name(), "Feed", TextWidget.of("F").maxLines(1)),
                    M3NavigationItem.of(DemoTab.GESTURES.name(), "Gestures", TextWidget.of("G").maxLines(1)),
                    M3NavigationItem.of(DemoTab.TEXT.name(), "Text", TextWidget.of("T").maxLines(1)),
                    M3NavigationItem.of(DemoTab.DIAGNOSTICS.name(), "Diag", TextWidget.of("D").maxLines(1)));
        }

        /// Builds the modal bottom sheet content for quick theme toggles and seed inspection.
        private Widget buildQuickSheetContent() {
            var togglePolarity = ActionButtonWidget.of("Toggle Light / Dark", () -> {
                var current = app.theme().peek();
                var next = current.appearance() == ThemeAppearance.DARK
                        ? ThemeAppearance.LIGHT
                        : ThemeAppearance.DARK;
                app.theme().set(current.withAppearance(next));
            });
            var closeBtn = ActionButtonWidget.of("Close", () -> sheetDetent.set(M3BottomSheet.Detent.HIDDEN));
            return ColumnWidget.create().gap(10f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                    TextWidget.of("Material You Quick Actions")
                            .style(s -> s.fontSize(18f).fontWeight(500)
                                    .bind(StyleKey.FOREGROUND, () -> Material3Tokens.from(environment()).colors().onSurface())),
                    M3ListItem.of("Active Seed Color")
                            .supporting("Updates automatically from Android wallpaper or OS accent.")
                            .trailing(TextWidget.bind(() -> formatHex(Material3Tokens.from(environment()).seedColor()))),
                    RowWidget.create().gap(8f).children(togglePolarity, closeBtn));
        }

        /// Tab 1: collapsible floating header over a bouncing virtualized sliver feed of MD3 cards.
        private Widget buildFeedTab() {
            var header = BoxWidget.create()
                    .style(s -> s.paddingInline(16f).paddingBlock(12f)
                            .bind(StyleKey.BACKGROUND, () -> Brush.solid(Material3Tokens.from(environment()).colors().primaryContainer())))
                    .children(TextWidget.of("Oruto Material 3 Feed")
                            .style(s -> s.fontSize(20f).fontWeight(500)
                                    .bind(StyleKey.FOREGROUND, () -> Material3Tokens.from(environment()).colors().onPrimaryContainer())));
            return SliverViewport.vertical()
                    .physics(BouncingScrollPhysics.INSTANCE)
                    .slivers(
                            SliverHeader.floating(header, 52f, 108f, true, true),
                            SliverList.of(cards, FeedCard::id, (item, index) -> BoxWidget.create()
                                    .style(s -> s.paddingInline(12f).paddingBlock(4f))
                                    .children(M3Card.elevated(
                                            M3ListItem.of(item.peek().title())
                                                    .supporting(item.peek().detail()))
                                            .padding(4f, 2f)),
                                    96f));
        }

        /// Tab 2: two-finger pinch/rotate area and interruptible spring-animated card.
        private Widget buildGesturesTab() {
            var recognizer = ScaleGestureRecognizer.builder()
                    .onUpdate(update -> {
                        pinchScale.set(update.scale());
                        pinchAngleDeg.set((float) Math.toDegrees(update.rotationRadians()));
                    })
                    .build();

            var playground = M3Card.filled(ColumnWidget.create().gap(8f).children(
                    TextWidget.of("Pinch & Rotate Playground").style(s -> s.fontSize(18f)),
                    TextWidget.bind(() -> String.format(Locale.ROOT,
                            "Scale: %.2fx  Rotation: %.1f deg",
                            pinchScale.get(), pinchAngleDeg.get()))))
                    .addGestureRecognizer(recognizer);

            var springBox = BoxWidget.create()
                    .height(100f)
                    .children(TextWidget.bind(() -> springExpanded.get()
                            ? "Expanded (Spring BOUNCY)" : "Compact (Tap to expand)"));
            var springCard = M3Card.elevated(springBox);
            var toggle = ActionButtonWidget.of("Toggle Spring Card", () -> app.withAnimation(SpringSpec.BOUNCY, () -> {
                boolean next = !springExpanded.peek();
                springExpanded.set(next);
                springBox.height(next ? 180f : 100f);
            }));
            return ColumnWidget.create().gap(12f)
                    .crossAxisAlignment(CrossAxisAlignment.STRETCH)
                    .style(s -> s.paddingInline(16f).paddingBlock(16f))
                    .children(playground, toggle, springCard);
        }

        /// Tab 3: single-line `TextInput` and multiline `TextEditor` wrapped in an outlined MD3 card.
        private Widget buildTextTab() {
            var single = TextInput.controlled(singleLineText, singleLineText::set)
                    .placeholder("Type single-line text");
            var editor = TextEditorWidget.of("Oruto Android IME\nTry composing CJK text here.")
                    .placeholder("Multiline notes");
            FlexItemWidget.grow(1f).applyTo(editor);
            return ColumnWidget.create().gap(12f)
                    .crossAxisAlignment(CrossAxisAlignment.STRETCH)
                    .style(s -> s.paddingInline(16f).paddingBlock(16f))
                    .children(
                            TextWidget.of("Text & CJK IME").style(s -> s.fontSize(18f)),
                            M3Card.outlined(ColumnWidget.create().gap(8f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                                    .children(single, TextWidget.bind(() -> "Characters: " + singleLineText.get().length()))),
                            editor);
        }

        /// Tab 4: live renderer backend, resolution, safe insets, surface generation, and active MD3 seed.
        private Widget buildDiagnosticsTab() {
            var backendBadge = BadgeWidget.bind(() -> app.activeBackendLabel().get(), Tone.POSITIVE);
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
            return ColumnWidget.create().gap(12f)
                    .crossAxisAlignment(CrossAxisAlignment.STRETCH)
                    .style(s -> s.paddingInline(16f).paddingBlock(16f))
                    .children(
                            M3Card.elevated(ColumnWidget.create().gap(10f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                                    TextWidget.of("Live GPU & Material You Diagnostics").style(s -> s.fontSize(18f)),
                                    M3ListItem.of("Renderer Backend").trailing(backendBadge).divider(true),
                                    M3ListItem.of("Active HCT Seed")
                                            .trailing(TextWidget.bind(() -> formatHex(Material3Tokens.from(environment()).seedColor())))
                                            .divider(true),
                                    surfaceInfo)));
        }
    }
}
