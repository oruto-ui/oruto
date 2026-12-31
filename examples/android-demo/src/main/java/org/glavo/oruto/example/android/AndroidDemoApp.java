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
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.FloatSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.animation.SpringSpec;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.View;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.ScaleGestureRecognizer;
import org.glavo.oruto.core.scroll.BouncingScrollPhysics;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.style.StyleSheet;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.SliverHeader;
import org.glavo.oruto.core.widgets.SliverList;
import org.glavo.oruto.core.widgets.SliverViewport;
import org.glavo.oruto.core.widgets.Stack;
import org.glavo.oruto.core.widgets.Switch;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.theme.material3.Material3MotionScheme;
import org.glavo.oruto.theme.material3.Material3Theme;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.theme.material3.color.Material3SchemeVariant;
import org.glavo.oruto.theme.material3.component.M3AdaptiveNavigationScaffoldWidget;
import org.glavo.oruto.theme.material3.component.M3BottomSheetWidget;
import org.glavo.oruto.theme.material3.component.M3CardWidget;
import org.glavo.oruto.theme.material3.component.M3FabWidget;
import org.glavo.oruto.theme.material3.component.M3ListItemWidget;
import org.glavo.oruto.theme.material3.component.M3NavigationItem;
import org.glavo.oruto.theme.material3.component.M3TopAppBarWidget;
import org.glavo.oruto.widgets.PresentationDetent;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.Badge;
import org.glavo.oruto.widgets.Tone;
import org.glavo.oruto.widgets.editor.TextEditor;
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
        return new DemoShellView(app, activeTab).materialize();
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

    /// Builds the four fresh destination items per adaptive layout branch.
    private static @Unmodifiable List<M3NavigationItem> buildNavItems() {
        return List.of(
                M3NavigationItem.of(DemoTab.FEED.name(), "Feed", Text.of("F").maxLines(1).materialize()),
                M3NavigationItem.of(DemoTab.GESTURES.name(), "Gestures", Text.of("G").maxLines(1).materialize()),
                M3NavigationItem.of(DemoTab.TEXT.name(), "Text", Text.of("T").maxLines(1).materialize()),
                M3NavigationItem.of(DemoTab.DIAGNOSTICS.name(), "Diag", Text.of("D").maxLines(1).materialize()));
    }

    /// Root declarative view wiring adaptive MD3 navigation, modal bottom sheet, dynamic accent sync, and Back handling.
    @NotNullByDefault
    private record DemoShellView(AppContext app, Signal<DemoTab> activeTab) implements View {
        @Override
        public WidgetSource build(BuildContext cx) {
            var sheetDetent = Signal.<@Nullable PresentationDetent>of(null);
            var pinchScale = Signal.ofFloat(1f);
            var pinchAngleDeg = Signal.ofFloat(0f);
            var springExpanded = Signal.ofBoolean(false);
            var springHeight = Signal.ofFloat(100f);
            var singleLineText = Signal.of("Hello Oruto Material 3");
            var cards = Signal.of(FEED_CARDS);

            // Track the active M3 bottom sheet so system Back dismisses it before switching tabs.
            var sheetRef = new @Nullable M3BottomSheetWidget[1];
            app.setBackHandler(() -> {
                var sheet = sheetRef[0];
                if (sheet != null && sheet.handleBack()) {
                    return true;
                }
                if (activeTab.peek() != DemoTab.FEED) {
                    activeTab.set(DemoTab.FEED);
                    return true;
                }
                return false;
            });

            cx.scope().effect(() -> {
                var env = cx.environment();
                @Nullable Color accent = env.get(Environment.SYSTEM_ACCENT_COLOR);
                if (accent == null) {
                    accent = env.get(Environment.SYSTEM_APPEARANCE).accentColor();
                }
                var desiredSeed = accent != null ? accent : Material3Theme.DEFAULT_SEED;
                var current = app.theme().peek();
                var tokens = current.extension(Material3Tokens.class);
                if (tokens != null && tokens.seedColor().toARGB8() == desiredSeed.toARGB8()) {
                    return;
                }
                var appearance = current.appearance();
                var guard = cx.mountGuard();
                cx.runtime().scheduleAfterCommit(() -> {
                    if (guard.isAlive()) {
                        app.theme().set(Material3Theme.of(appearance, desiredSeed,
                                tokens != null ? tokens.variant() : Material3SchemeVariant.TONAL_SPOT,
                                tokens != null ? tokens.contrastLevel() : 0.0,
                                tokens != null ? tokens.motion() : Material3MotionScheme.STANDARD,
                                current.density()));
                    }
                });
            });

            ReadableSignal<String> selectedId = Signal.computed(() -> activeTab.get().name());
            var quickSheetContent = new QuickSheetView(app, sheetDetent);
            var scaffoldSpec = new ScaffoldSpec(
                    selectedId,
                    id -> activeTab.set(DemoTab.valueOf(id)),
                    () -> Switch.of(activeTab, selected -> switch (selected) {
                        case FEED -> new FeedTabView(cards);
                        case GESTURES -> new GesturesTabView(app, pinchScale, pinchAngleDeg, springExpanded, springHeight);
                        case TEXT -> new TextTabView(singleLineText);
                        case DIAGNOSTICS -> new DiagnosticsTabView(app);
                    }),
                    () -> sheetDetent.set(PresentationDetent.MEDIUM));
            var sheetSpec = new SheetOverlaySpec(quickSheetContent, sheetDetent, sheetRef);

            return Stack.of(scaffoldSpec, sheetSpec);
        }
    }

    /// Modal bottom sheet content for quick theme toggles and active HCT seed inspection.
    @NotNullByDefault
    private record QuickSheetView(AppContext app, Signal<@Nullable PresentationDetent> sheetDetent) implements View {
        @Override
        public WidgetSource build(BuildContext cx) {
            var env = cx.environment();
            var seedHex = Signal.computed(() -> formatHex(Material3Tokens.from(env).seedColor()));
            var togglePolarity = ActionButton.of("Toggle Light / Dark", () -> {
                var current = app.theme().peek();
                var next = current.appearance() == ThemeAppearance.DARK
                        ? ThemeAppearance.LIGHT
                        : ThemeAppearance.DARK;
                app.theme().set(current.withAppearance(next));
            });
            var closeBtn = ActionButton.of("Close", () -> sheetDetent.set(null));
            return Flex.column(
                    Text.of("Material You Quick Actions")
                            .fontSize(18f)
                            .fontWeight(500)
                            .style(StyleSheet.of(s -> s.bind(StyleKey.FOREGROUND,
                                    () -> Material3Tokens.from(env).colors().onSurface()))),
                    new M3SeedListItem(seedHex),
                    Flex.row(togglePolarity, closeBtn).gap(8f))
                    .gap(10f)
                    .crossAxisAlignment(CrossAxisAlignment.STRETCH);
        }
    }

    /// Tab 1: collapsible floating header over a bouncing virtualized sliver feed of MD3 cards.
    @NotNullByDefault
    private record FeedTabView(Signal<@Unmodifiable List<FeedCard>> cards) implements View {
        @Override
        public WidgetSource build(BuildContext cx) {
            return new FeedSliverSpec(cards);
        }
    }

    /// Tab 2: two-finger pinch/rotate area and interruptible spring-animated card.
    @NotNullByDefault
    private record GesturesTabView(
            AppContext app,
            FloatSignal pinchScale,
            FloatSignal pinchAngleDeg,
            BooleanSignal springExpanded,
            FloatSignal springHeight
    ) implements View {
        @Override
        public WidgetSource build(BuildContext cx) {
            ReadableSignal<String> readout = Signal.computed(() -> String.format(Locale.ROOT,
                    "Scale: %.2fx  Rotation: %.1f deg",
                    pinchScale.get(), pinchAngleDeg.get()));
            var springLabel = Signal.computed(() -> springExpanded.get()
                    ? "Expanded (Spring BOUNCY)" : "Compact (Tap to expand)");
            var recognizer = ScaleGestureRecognizer.builder()
                    .onUpdate(update -> {
                        pinchScale.set(update.scale());
                        pinchAngleDeg.set((float) Math.toDegrees(update.rotationRadians()));
                    })
                    .build();

            var playground = new GestureCardSpec(
                    Flex.column(
                            Text.of("Pinch & Rotate Playground").fontSize(18f),
                            Text.of(readout))
                            .gap(8f),
                    recognizer);

            var toggle = ActionButton.of("Toggle Spring Card", () -> app.withAnimation(SpringSpec.BOUNCY, () -> {
                boolean next = !springExpanded.peek();
                springExpanded.set(next);
                springHeight.set(next ? 180f : 100f);
            }));

            var springCard = new M3ElevatedCardSpec(
                    Box.of(Text.of(springLabel)).height(springHeight));

            return Flex.column(playground, toggle, springCard)
                    .gap(12f)
                    .crossAxisAlignment(CrossAxisAlignment.STRETCH)
                    .style(StyleSheet.of(s -> s.paddingInline(16f).paddingBlock(16f)));
        }
    }

    /// Tab 3: single-line `TextInput` and multiline `TextEditor` wrapped in an outlined MD3 card.
    @NotNullByDefault
    private record TextTabView(Signal<String> singleLineText) implements View {
        @Override
        public WidgetSource build(BuildContext cx) {
            var charCount = Signal.computed(() -> "Characters: " + singleLineText.get().length());
            var editor = TextEditor.of("Oruto Android IME\nTry composing CJK text here.")
                    .placeholder("Multiline notes");
            return Flex.column(
                    Text.of("Text & CJK IME").fontSize(18f),
                    new M3OutlinedCardSpec(
                            Flex.column(
                                    new SingleLineInputSpec(singleLineText),
                                    Text.of(charCount))
                                    .gap(8f)
                                    .crossAxisAlignment(CrossAxisAlignment.STRETCH)),
                    Flex.grow(1f, editor))
                    .gap(12f)
                    .crossAxisAlignment(CrossAxisAlignment.STRETCH)
                    .style(StyleSheet.of(s -> s.paddingInline(16f).paddingBlock(16f)));
        }
    }

    /// Tab 4: live renderer backend, resolution, safe insets, surface generation, and active MD3 seed.
    @NotNullByDefault
    private record DiagnosticsTabView(AppContext app) implements View {
        @Override
        public WidgetSource build(BuildContext cx) {
            var env = cx.environment();
            var seedHex = Signal.computed(() -> formatHex(Material3Tokens.from(env).seedColor()));
            var surfaceInfo = Signal.computed(() -> {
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
            return Flex.column(
                    new M3ElevatedCardSpec(
                            Flex.column(
                                    Text.of("Live GPU & Material You Diagnostics").fontSize(18f),
                                    new M3DiagRowSpec("Renderer Backend",
                                            Badge.of(app.activeBackendLabel(), Tone.POSITIVE)),
                                    new M3DiagRowSpec("Active HCT Seed", Text.of(seedHex)),
                                    Text.of(surfaceInfo))
                                    .gap(10f)
                                    .crossAxisAlignment(CrossAxisAlignment.STRETCH)))
                    .gap(12f)
                    .crossAxisAlignment(CrossAxisAlignment.STRETCH)
                    .style(StyleSheet.of(s -> s.paddingInline(16f).paddingBlock(16f)));
        }
    }

    /// Leaf spec bridging `M3AdaptiveNavigationScaffold` into the declarative shell.
    @NotNullByDefault
    private record ScaffoldSpec(
            ReadableSignal<String> selectedId,
            java.util.function.Consumer<String> onSelect,
            java.util.function.Supplier<WidgetSpec> bodyFactory,
            Runnable onFabClick
    ) implements WidgetSpec {
        @Override
        public Widget materialize() {
            return new M3AdaptiveNavigationScaffoldWidget(
                    AndroidDemoApp::buildNavItems,
                    selectedId,
                    onSelect,
                    () -> bodyFactory.get().materialize())
                    .topBar(() -> M3TopAppBarWidget.of("Oruto Material 3"))
                    .fab(() -> {
                        var plus = TextWidgetWithTheme();
                        return M3FabWidget.of(plus, "Quick actions", onFabClick);
                    });
        }

        /// Builds the themed `+` glyph inside the FAB.
        private static Widget TextWidgetWithTheme() {
            var label = Text.of("+").fontSize(22f).fontWeight(500).materialize();
            label.style(s -> s.bind(StyleKey.FOREGROUND,
                    () -> Material3Tokens.from(label.environment()).colors().onPrimaryContainer()));
            return label;
        }
    }

    /// Leaf spec bridging modal `M3BottomSheet` while publishing the active instance for Back handling.
    @NotNullByDefault
    private record SheetOverlaySpec(
            WidgetSpec content,
            Signal<@Nullable PresentationDetent> detent,
            @Nullable M3BottomSheetWidget[] sheetRef
    ) implements WidgetSpec {
        @Override
        public Widget materialize() {
            var sheet = M3BottomSheetWidget.modal(content.materialize(), detent, detent::set);
            sheetRef[0] = sheet;
            return sheet;
        }
    }

    /// Leaf spec wrapping `SliverViewport` for the bouncing MD3 card feed.
    @NotNullByDefault
    private record FeedSliverSpec(Signal<@Unmodifiable List<FeedCard>> cards) implements WidgetSpec {
        @Override
        public Widget materialize() {
            var header = Box.of(
                    Text.of("Oruto Material 3 Feed").fontSize(20f).fontWeight(500))
                    .paddingInline(16f)
                    .paddingBlock(12f)
                    .materialize();
            header.style(s -> s.bind(StyleKey.BACKGROUND,
                    () -> Brush.solid(Material3Tokens.from(header.environment()).colors().primaryContainer())));
            var title = header.children().getFirst();
            title.style(s -> s.bind(StyleKey.FOREGROUND,
                    () -> Material3Tokens.from(title.environment()).colors().onPrimaryContainer()));
            return SliverViewport.vertical()
                    .physics(BouncingScrollPhysics.INSTANCE)
                    .slivers(
                            SliverHeader.floating(header, 52f, 108f, true, true),
                            SliverList.of(cards, FeedCard::id, (item, _) -> Box.of(
                                    new M3ElevatedCardSpec(
                                            new M3FeedCardItem(item.peek().title(), item.peek().detail())))
                                    .paddingInline(12f)
                                    .paddingBlock(4f)
                                    .materialize(),
                                    96f));
        }
    }

    /// Leaf spec for an elevated `M3Card`.
    @NotNullByDefault
    private record M3ElevatedCardSpec(WidgetSpec child) implements WidgetSpec {
        @Override
        public Widget materialize() {
            return M3CardWidget.elevated(child.materialize());
        }
    }

    /// Leaf spec for an outlined `M3CardWidget`.
    @NotNullByDefault
    private record M3OutlinedCardSpec(WidgetSpec child) implements WidgetSpec {
        @Override
        public Widget materialize() {
            return M3CardWidget.outlined(child.materialize());
        }
    }

    /// Leaf spec for a filled `M3CardWidget` with an attached multi-touch scale gesture recognizer.
    @NotNullByDefault
    private record GestureCardSpec(WidgetSpec child, ScaleGestureRecognizer recognizer) implements WidgetSpec {
        @Override
        public Widget materialize() {
            var card = M3CardWidget.filled(child.materialize());
            card.addGestureRecognizer(recognizer);
            return card;
        }
    }

    /// Leaf spec wrapping `M3ListItemWidget` for a feed card row.
    @NotNullByDefault
    private record M3FeedCardItem(String title, String detail) implements WidgetSpec {
        @Override
        public Widget materialize() {
            return M3ListItemWidget.of(title).supporting(detail);
        }
    }

    /// Leaf spec wrapping `M3ListItemWidget` for the quick-actions active seed readout.
    @NotNullByDefault
    private record M3SeedListItem(ReadableSignal<String> seedHex) implements WidgetSpec {
        @Override
        public Widget materialize() {
            return M3ListItemWidget.of("Active Seed Color")
                    .supporting("Updates automatically from Android wallpaper or OS accent.")
                    .trailing(Text.of(seedHex).materialize());
        }
    }

    /// Leaf spec wrapping a diagnostic `M3ListItemWidget` with a trailing declarative widget.
    @NotNullByDefault
    private record M3DiagRowSpec(String label, WidgetSpec trailing) implements WidgetSpec {
        @Override
        public Widget materialize() {
            return M3ListItemWidget.of(label).trailing(trailing.materialize()).divider(true);
        }
    }

    /// Leaf spec wrapping a controlled single-line `TextInput`.
    @NotNullByDefault
    private record SingleLineInputSpec(Signal<String> text) implements WidgetSpec {
        @Override
        public Widget materialize() {
            return TextInput.controlled(text, text::set).placeholder("Type single-line text");
        }
    }
}
