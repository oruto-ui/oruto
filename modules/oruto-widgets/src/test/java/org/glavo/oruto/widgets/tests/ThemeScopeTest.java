package org.glavo.oruto.widgets.tests;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Point;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.EnvironmentProvider;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.control.Control;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.control.ControlSkinProvider;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.focus.FocusVisualStyle;
import org.glavo.oruto.core.host.RenderThreadingMode;
import org.glavo.oruto.core.host.VirtualOutputHost;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceKey;
import org.glavo.oruto.spi.resource.ResourceKind;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.EnvironmentScope;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.spi.surface.PopupAnchor;
import org.glavo.oruto.spi.surface.PopupFlipRule;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.Density;
import org.glavo.oruto.theme.SkinRegistry;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.core.interaction.Indication;
import org.glavo.oruto.core.interaction.IndicationInstance;
import org.glavo.oruto.theme.StateLayerIndication;
import org.glavo.oruto.theme.ThemeScope;
import org.glavo.oruto.theme.Themes;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.Popover;
import org.glavo.oruto.widgets.Tooltip;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests covering {@link ThemeScope}, theme-owned skin resolution, custom provider precedence,
/// {@link Environment#FOCUS_VISUAL_STYLE} sync, overlay inheritance, and native popup theme inheritance.
@NotNullByDefault
final class ThemeScopeTest {
    /// Creates a theme variant carrying a custom ActionButton skin counting measure calls.
    private static Theme themeWithCounter(Theme base, AtomicInteger counter) {
        var registry = SkinRegistry.EMPTY
                .with(ActionButtonWidget.class, () -> new ControlSkin<ActionButtonWidget>() {
                    @Override public LayoutMetrics measure(ActionButtonWidget c, LayoutContext cx, BoxConstraints limits) {
                        counter.incrementAndGet();
                        var size = limits.constrain(new Size(80f, c.theme().height(c.size())));
                        return LayoutMetrics.of(size.width(), size.height());
                    }

                    @Override public void paint(ActionButtonWidget c, Canvas canvas, Rect box, float scale) {}
                });
        return base.withSkins(registry);
    }

    @Test void isolatesNestedStaticThemesSkinsAndTextForeground() {
        var outerCount = new AtomicInteger();
        var innerCount = new AtomicInteger();
        var outerTheme = themeWithCounter(Themes.light(), outerCount);
        var innerTheme = themeWithCounter(Themes.dark(), innerCount);

        var outerBtn = ActionButton.of("Outer", () -> {}).materialize();
        var outerText = Text.of("Outer text").materialize();
        var innerBtn = ActionButton.of("Inner", () -> {}).materialize();
        var innerText = Text.of("Inner text").materialize();
        var innerInput = TextInput.create();

        var root = Flex.block(
                () -> outerBtn,
                () -> outerText,
                ThemeScope.of(innerTheme, Flex.block(
                        () -> innerBtn,
                        () -> innerText,
                        () -> innerInput))).materialize();

        try (var p = HeadlessTestPlatform.create(new Size(600f, 400f), 1f, outerTheme.palette().canvas())) {
            p.mount(root, outerTheme.environment().with(TextWidget.FONTS, TestFonts.chain()));
            p.advanceTime(Duration.ofMillis(16));

            assertTrue(outerCount.get() > 0);
            assertTrue(innerCount.get() > 0);
            assertSame(outerTheme, Theme.from(outerBtn.environment()));
            assertSame(innerTheme, Theme.from(innerBtn.environment()));
            assertSame(innerTheme, Theme.from(innerInput.environment()));
            assertEquals(outerTheme.palette().textPrimary(), outerText.presented(StyleKey.FOREGROUND));
            assertEquals(innerTheme.palette().textPrimary(), innerText.presented(StyleKey.FOREGROUND));
            assertNotEquals(outerTheme.palette().textPrimary(), innerTheme.palette().textPrimary());
        }
    }

    @Test void switchesDynamicThemeInPlaceWithoutRemountingOrLosingFocus() {
        var lightCount = new AtomicInteger();
        var darkCount = new AtomicInteger();
        var packA = themeWithCounter(Themes.light().withDensity(Density.COMPACT), lightCount);
        var packB = themeWithCounter(Themes.dark().withDensity(Density.TOUCH), darkCount);
        var localSignal = Signal.of(packA);

        var innerBtn = (ActionButtonWidget) ActionButton.of("Dynamic", () -> {}).materialize();
        var root = ThemeScope.of(localSignal, Box.of(() -> innerBtn)).materialize();

        try (var p = HeadlessTestPlatform.create(new Size(400f, 200f), 1f, Color.WHITE)) {
            p.mount(root, Themes.light().environment());
            p.advanceTime(Duration.ofMillis(16));

            var initialMount = innerBtn.mountId();
            var initialBehavior = innerBtn.behavior();
            p.runtime().focusManager().requestFocus(new FocusTarget(innerBtn), FocusOrigin.KEYBOARD);
            p.advanceTime(Duration.ofMillis(16));
            assertEquals(Density.COMPACT, Theme.from(innerBtn.environment()).density());
            assertTrue(lightCount.get() > 0);
            int beforeDark = darkCount.get();

            localSignal.set(packB);
            p.advanceTime(Duration.ofMillis(16));

            assertEquals(initialMount, innerBtn.mountId());
            assertSame(initialBehavior, innerBtn.behavior());
            assertTrue(p.runtime().focusManager().currentFocus() != null
                    && p.runtime().focusManager().currentFocus().widget() == innerBtn);
            assertEquals(Density.TOUCH, Theme.from(innerBtn.environment()).density());
            assertEquals(ThemeAppearance.DARK, Theme.from(innerBtn.environment()).appearance());
            assertTrue(darkCount.get() > beforeDark);
        }
    }

    @Test void derivedAppearanceTracksDynamicRootTheme() {
        var countA = new AtomicInteger();
        var countB = new AtomicInteger();
        var rootLightA = themeWithCounter(Themes.light(), countA);
        var rootLightB = themeWithCounter(Themes.light().withDensity(Density.TOUCH), countB);
        var rootSignal = Signal.of(rootLightA);

        var innerBtn = ActionButton.of("Derived", () -> {}).materialize();
        var root = ThemeScope.appearance(ThemeAppearance.DARK, Box.of(() -> innerBtn)).materialize();

        try (var p = HeadlessTestPlatform.create(new Size(400f, 200f), 1f, Color.WHITE)) {
            p.mount(root, Theme.dynamic(rootSignal).environment());
            p.advanceTime(Duration.ofMillis(16));

            var mountId = innerBtn.mountId();
            assertEquals(ThemeAppearance.DARK, Theme.from(innerBtn.environment()).appearance());
            assertEquals(Density.COMFORTABLE, Theme.from(innerBtn.environment()).density());
            int beforeB = countB.get();

            rootSignal.set(rootLightB);
            p.advanceTime(Duration.ofMillis(16));

            assertEquals(mountId, innerBtn.mountId());
            assertEquals(ThemeAppearance.DARK, Theme.from(innerBtn.environment()).appearance());
            assertEquals(Density.TOUCH, Theme.from(innerBtn.environment()).density());
            assertTrue(countB.get() > beforeB);
        }
    }

    @Test void fixesEnvironmentScopeThemeOnlyOverrideWhileHonoringCustomProvider() {
        var outerCount = new AtomicInteger();
        var innerCount = new AtomicInteger();
        var customCount = new AtomicInteger();
        var outerTheme = themeWithCounter(Themes.light(), outerCount);
        var innerTheme = themeWithCounter(Themes.dark(), innerCount);

        ControlSkinProvider customProvider = new ControlSkinProvider() {
            @Override @SuppressWarnings("unchecked")
            public <C extends Control<?, ?>> ControlSkin<C> resolve(C control, ControlSkin<C> fallback) {
                return control instanceof ActionButtonWidget
                        ? (ControlSkin<C>) new ControlSkin<ActionButtonWidget>() {
                    @Override public LayoutMetrics measure(ActionButtonWidget c, LayoutContext cx, BoxConstraints limits) {
                        customCount.incrementAndGet();
                        return LayoutMetrics.of(90f, 36f);
                    }

                    @Override public void paint(ActionButtonWidget c, Canvas canvas, Rect box, float scale) {}
                } : fallback;
            }
        };

        var themeOnlyBtn = ActionButton.of("ThemeOnly", () -> {}).materialize();
        var customBtn = ActionButton.of("Custom", () -> {}).materialize();
        var root = Flex.block(
                EnvironmentScope.with(Theme.KEY, innerTheme, Box.of(() -> themeOnlyBtn)),
                EnvironmentScope.with(ControlSkinProvider.KEY, customProvider,
                        EnvironmentScope.with(Theme.KEY, innerTheme, Box.of(() -> customBtn)))).materialize();

        try (var p = HeadlessTestPlatform.create(new Size(400f, 200f), 1f, Color.WHITE)) {
            p.mount(root, outerTheme.environment());
            p.advanceTime(Duration.ofMillis(16));

            assertTrue(innerCount.get() > 0, "Theme-only override must resolve inner theme skins");
            assertEquals(0, outerCount.get(), "Theme-only override must not stay stuck on outer theme skins");
            assertTrue(customCount.get() > 0, "Explicit custom ControlSkinProvider must win");
        }
    }

    @Test void syncsFocusVisualStyleAndInheritsIntoOverlaysAndNativePopups() {
        var outerTheme = Themes.light();
        var innerTheme = Themes.dark();
        var outerFocus = new FocusVisualStyle(
                outerTheme.palette().focusRing(),
                outerTheme.palette().canvas(),
                2f, 1f, 2f, CornerRadii.all(6f));

        var open = Signal.ofBoolean(true);
        var popContent = Text.of("Pop").materialize();
        WidgetSpec popSpec = () -> popContent;
        var tipAnchor = ActionButton.of("Tip", () -> {}).materialize();
        var innerAnchor = ActionButton.of("Anchor", () -> {}).materialize();
        var scoped = ThemeScope.of(innerTheme, Flex.block(
                Popover.controlled(open, open::set, () -> innerAnchor, () -> popSpec),
                Tooltip.of(() -> tipAnchor, "Help"))).materialize();

        var tracker = new ResourceLifecycleTracker();
        tracker.registerBorrowed(new ResourceKey(ResourceKind.FONT, 1L), () -> {});
        try (var host = new VirtualOutputHost();
             var window = host.createWindow(new WindowDescriptor("Owner", new Size(640f, 480f), true, true));
             var ui = new UIRuntime();
             var session = new WindowHostSession(host, window, ui, (_, _, _, _, _) -> true,
                     tracker, RenderThreadingMode.INLINE)) {
            var root = new EnvironmentProvider(
                    outerTheme.environment()
                            .with(TextWidget.FONTS, TestFonts.chain())
                            .with(Environment.FOCUS_VISUAL_STYLE, outerFocus),
                    scoped);
            session.mount(root);
            session.commit();

            var synced = innerAnchor.environment().get(Environment.FOCUS_VISUAL_STYLE);
            assertNotNull(synced);
            assertEquals(innerTheme.palette().focusRing(), synced.primaryColor());
            assertEquals(innerTheme.palette().canvas(), synced.secondaryColor());
            assertEquals(ThemeAppearance.DARK, Theme.from(popContent.environment()).appearance());

            // Native popup opened with anchor owner inherits local dark theme and skins.
            var popupRoot = BoxWidget.create();
            try (var popup = session.openPopup(innerAnchor,
                    new PopupAnchor(new Rect(10, 10, 40, 30), new Point(0, 4), PopupFlipRule.FLIP_BOTH),
                    new Size(160f, 120f), popupRoot)) {
                popup.commit();
                assertEquals(ThemeAppearance.DARK, Theme.from(popupRoot.environment()).appearance());
                assertEquals(innerTheme.palette().textPrimary(), Theme.from(popupRoot.environment()).palette().textPrimary());
            }
        }
    }

    @Test void switchesDefaultIndicationDynamicallyAcrossThemesWithZeroTickers() {
        Indication customRipple = (_, _) -> IndicationInstance.NOOP;
        var themeA = Themes.light().withExtension(Indication.class, customRipple);
        var themeB = Themes.dark();
        var active = Signal.of(themeA);
        var target = BoxWidget.create().size(64f, 32f);
        var root = ThemeScope.of(active, () -> target).materialize();

        try (var p = HeadlessTestPlatform.create(new Size(240f, 120f), 1f, themeA.palette().canvas())) {
            p.mount(root, themeA.environment().with(TextWidget.FONTS, TestFonts.chain()));
            assertSame(customRipple, target.environment().get(Environment.INDICATION));
            assertEquals(0, p.runtime().activeTickers());

            active.set(themeB);
            p.advanceTime(Duration.ofMillis(16));
            assertSame(StateLayerIndication.INSTANCE, target.environment().get(Environment.INDICATION));
            assertEquals(0, p.runtime().activeTickers());
        }
    }
}
