package org.glavo.oruto.example.gallery;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorManagementPolicy;
import org.glavo.oruto.base.color.ToneMappingMode;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.animation.Easing;
import org.glavo.oruto.core.animation.Edge;
import org.glavo.oruto.core.animation.PresenceTransition;
import org.glavo.oruto.core.animation.SpringSpec;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.View;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.host.WindowManager;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.style.TweenTransition;
import org.glavo.oruto.core.widgets.AnimatedSize;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.BreakpointSwitch;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.EnvironmentScope;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.ReadableStage;
import org.glavo.oruto.core.widgets.ScrollView;
import org.glavo.oruto.core.widgets.Stack;
import org.glavo.oruto.core.widgets.Switch;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.devtools.DevToolsSession;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.tree.Scene;
import org.glavo.oruto.spi.host.ColorScheme;
import org.glavo.oruto.spi.host.SystemAppearance;
import org.glavo.oruto.spi.surface.TitlebarCapability;
import org.glavo.oruto.spi.surface.WindowSurface;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.TextOrientation;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.Density;
import org.glavo.oruto.theme.PlatformEtiquette;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.theme.spectrum2.Spectrum2Accent;
import org.glavo.oruto.theme.spectrum2.Spectrum2Appearance;
import org.glavo.oruto.widgets.ComboBoxWidget;
import org.glavo.oruto.widgets.CommandItem;
import org.glavo.oruto.widgets.CommandPalette;
import org.glavo.oruto.widgets.CommandPaletteController;
import org.glavo.oruto.widgets.Drawer;
import org.glavo.oruto.widgets.DrawerSide;
import org.glavo.oruto.widgets.IconButton;
import org.glavo.oruto.widgets.IconButtonWidget;
import org.glavo.oruto.widgets.MenuBar;
import org.glavo.oruto.widgets.MenuBarMenu;
import org.glavo.oruto.widgets.MenuItem;
import org.glavo.oruto.widgets.Titlebar;
import org.glavo.oruto.widgets.ToastHost;
import org.glavo.oruto.widgets.Tooltip;
import org.glavo.oruto.widgets.TooltipPlacement;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Responsive gallery shell, commands, Appearance Studio, and seven-room routing for a single window.
@NotNullByDefault
record GalleryShell(GalleryState state, WindowHostSession session, WindowSurface window, DemoFonts fonts,
                    CaptureUtility utility, EditorPage.FileActions files, FontActions picker,
                    Renderers renderers, @Nullable DesktopActions desktop,
                    Supplier<WidgetSpec> graphics, Consumer<Scene> exportChart) {
    /// Hysteresis lower threshold entering compact layout (avoids oscillation around 900dp).
    private static final float COMPACT_ENTER_WIDTH = 888f;
    /// Hysteresis upper threshold exiting compact layout (avoids oscillation around 900dp).
    private static final float COMPACT_EXIT_WIDTH = 912f;
    /// Physical viewport width breakpoint collapsing the sidebar rail into a navigation drawer.
    private static final float COMPACT_BREAKPOINT = 900f;
    /// Maximum readable width for scrollable horizontal showcase pages.
    private static final float STAGE_MAX_WIDTH = 1160f;

    /// Host font picker and loader for all three font selectors.
    @NotNullByDefault
    record FontActions(ReadableSignal<@Nullable Widget> active, FontPicker.Opener open,
                       Consumer<Consumer<String>> load) {}

    /// Available renderer generations and the user's handoff request.
    @NotNullByDefault
    record Renderers(Function<String, @Unmodifiable List<BackendOption>> options, Consumer<BackendOption> select) {}

    /// Actions that need a native application window or a desktop file system.
    @NotNullByDefault
    record DesktopActions(@Nullable DevToolsSession tools, Runnable quit, Runnable exportPDF,
                          Consumer<Widget> summary, Function<String, MediaPage.Probe> probe,
                          @Nullable TerminalPage.Launcher terminal) {}

    /// Initial text, writing mode and theme shared by hosted windows.
    static Environment environment(GalleryState state, DemoFonts fonts) {
        var initial = state.messages();
        return Theme.dynamic(state.theme).environment()
                .with(TextWidget.FONTS, fonts.chain(initial.locale(), state.uiFontFamily.peek()))
                .with(Environment.FONT_MANAGER, fonts.manager())
                .with(Environment.LOCALE, initial.locale())
                .with(Environment.WRITING_MODE, state.writingMode())
                .with(Environment.TEXT_DIRECTION, initial.isRightToLeft() ? TextDirection.RTL : TextDirection.LTR)
                .with(Environment.HIGH_CONTRAST, state.theme.peek().appearance() == ThemeAppearance.HIGH_CONTRAST)
                .with(Environment.COLOR_MANAGEMENT_POLICY, state.colorPolicy.peek())
                .with(Environment.TONE_MAPPING_MODE, state.toneMapping.peek());
    }

    /// Keeps mounted content and host-owned surfaces in sync with the gallery preferences.
    static void observe(Widget root, GalleryState state, DemoFonts fonts, WindowHostSession session,
                        WindowManager windowManager, Runnable dismiss) {
        var focused = new boolean[]{session.isWindowFocused()};
        root.mountScope().effect(() -> {
            boolean active = root.environment().get(Environment.WINDOW_FOCUSED);
            if (active && !focused[0]) session.runtime().scheduleAfterCommit(state::refreshLanguage);
            focused[0] = active;
        });
        var applied = new StudioMessages[]{state.messages()};
        var appliedMode = new WritingMode[]{state.writingMode()};
        var appliedFont = new String[]{state.uiFontFamily.peek()};
        var appliedCatalog = new int[]{state.fontCatalogRevision.peek()};
        root.mountScope().effect(() -> {
            var messages = state.messages();
            String fontFamily = state.uiFontFamily.get();
            state.chineseVertical.get();
            var writingMode = state.writingMode();
            boolean localeChanged = messages != applied[0] || writingMode != appliedMode[0];
            appliedMode[0] = writingMode;
            int catalog = state.fontCatalogRevision.get();
            boolean fontChanged = !fontFamily.equals(appliedFont[0]) || catalog != appliedCatalog[0];
            appliedCatalog[0] = catalog;
            if (!localeChanged && !fontChanged) return;
            applied[0] = messages;
            appliedFont[0] = fontFamily;
            session.runtime().scheduleAfterCommit(() -> {
                if (!root.isMounted()) return;
                var language = messages.locale();
                var direction = messages.isRightToLeft() ? TextDirection.RTL : TextDirection.LTR;
                var chain = fonts.chain(language, fontFamily);
                if (localeChanged) dismiss.run();
                windowManager.updateBaseEnvironment(current -> current
                        .with(Environment.LOCALE, language)
                        .with(Environment.TEXT_DIRECTION, direction)
                        .with(Environment.WRITING_MODE, writingMode)
                        .with(TextWidget.FONTS, chain));
            });
        });
        var lastBg = new Color[]{state.theme.peek().palette().canvas()};
        var lastHighContrast = new boolean[]{
                state.theme.peek().appearance() == ThemeAppearance.HIGH_CONTRAST};
        root.mountScope().effect(() -> {
            var currentTheme = state.theme.get();
            var next = currentTheme.palette().canvas();
            boolean highContrast = currentTheme.appearance() == ThemeAppearance.HIGH_CONTRAST;
            boolean bgChanged = !next.equals(lastBg[0]);
            boolean hcChanged = highContrast != lastHighContrast[0];
            if (bgChanged || hcChanged) {
                lastBg[0] = next;
                lastHighContrast[0] = highContrast;
                session.runtime().scheduleAfterCommit(() -> {
                    if (bgChanged) session.setBackgroundColor(next);
                    if (hcChanged && root.isMounted()) {
                        windowManager.updateBaseEnvironment(current ->
                                current.with(Environment.HIGH_CONTRAST, highContrast));
                    }
                });
            }
        });
        var lastPolicy = new ColorManagementPolicy[]{state.colorPolicy.peek()};
        var lastTone = new ToneMappingMode[]{state.toneMapping.peek()};
        root.mountScope().effect(() -> {
            var nextPolicy = state.colorPolicy.get();
            var nextTone = state.toneMapping.get();
            if (nextPolicy == lastPolicy[0] && nextTone == lastTone[0]) return;
            lastPolicy[0] = nextPolicy;
            lastTone[0] = nextTone;
            session.runtime().scheduleAfterCommit(() -> {
                if (!root.isMounted()) return;
                windowManager.updateBaseEnvironment(current -> current
                        .with(Environment.COLOR_MANAGEMENT_POLICY, nextPolicy)
                        .with(Environment.TONE_MAPPING_MODE, nextTone));
            });
        });
    }

    /// Defers renderer changes until the current input dispatch has completed.
    private void selectRenderer(BackendOption option, Runnable afterSwitch) {
        session.platformHost().eventLoop().post(() -> {
            if (session.runtime().isClosed()) return;
            renderers.select().accept(option);
            afterSwitch.run();
        });
    }

    /// Keeps the control mounted while the selected renderer changes.
    private WidgetSpec backendControl() {
        var options = Signal.computed(() -> renderers.options().apply(state.backendId.get()));
        return Switch.of(options, choices -> choices.size() == 1
                ? GalleryComponents.badge(() -> state.backendLabel(choices.getFirst()), GalleryComponents.Tone.INFORMATIVE)
                : buildBackendCombo(choices));
    }

    /// Resolves the single active {@link BackendOption} matching both backend ID and optional physical adapter index.
    static @Nullable BackendOption resolveActiveBackend(
            List<BackendOption> choices, String activeId, @Nullable Integer activeAdapterIndex) {
        return BackendOption.resolveActive(choices, activeId, activeAdapterIndex);
    }

    /// Restores the focused editor after a pointer-driven handoff.
    private WidgetSpec buildBackendCombo(@Unmodifiable List<BackendOption> choices) {
        return () -> {
            var selected = Signal.computed(() -> {
                @Nullable var active = resolveActiveBackend(
                        choices, state.backendId.get(), state.backendAdapterIndex.get());
                return active != null ? active : choices.getLast();
            });
            var previous = new AtomicReference<@Nullable FocusTarget>();
            var control = ComboBoxWidget.controlled(choices, state::backendLabel, selected, option -> {
                var focus = session.runtime().focusManager();
                var trigger = focus.currentFocus();
                var restore = previous.getAndSet(null);
                selectRenderer(option, () -> {
                    if (restore != null && restore.widget().isMounted() && Objects.equals(trigger, focus.currentFocus())) {
                        focus.requestFocus(restore, FocusOrigin.PROGRAMMATIC);
                    }
                });
            });
            control.testTag("gallery.renderer");
            control.onFocus(event -> {
                if (event.origin() == FocusOrigin.POINTER) previous.set(event.relatedTarget());
            });
            control.onBlur(event -> previous.set(null));
            return control;
        };
    }

    /// Applies OS appearance changes when following the system color scheme.
    private void applySystemTheme(SystemAppearance value) {
        state.systemAccent.set(value.accentColor());
        if (state.followSystem.peek()) {
            var appearance = value.highContrast() ? ThemeAppearance.HIGH_CONTRAST
                    : value.colorScheme() == ColorScheme.DARK ? ThemeAppearance.DARK : ThemeAppearance.LIGHT;
            state.setAppearance(appearance);
        }
    }

    /// Resumes appearance tracking without changing the pack, accent or density.
    private void followSystem() {
        state.followSystem.set(true);
        applySystemTheme(session.systemAppearance());
        session.addAppearanceListener(this::applySystemTheme);
    }

    /// Retains the gallery model while rebuilding localized controls.
    WidgetSpec view() {
        applySystemTheme(session.systemAppearance());

        var shell = Signal.computed(() -> {
            var locale = state.locale.get();
            state.chineseVertical.get();
            return new Layout(locale, state.writingMode());
        });
        return ToastHost.of(state.toasts,
                Switch.of(shell, key -> {
                    var messages = StudioMessages.forLocale(key.locale());
                    var direction = messages.isRightToLeft() ? TextDirection.RTL : TextDirection.LTR;
                    // Apply locale, direction, and writing mode synchronously so a newly mounted shell
                    // measures in its target orientation before the deferred base-environment update runs.
                    return EnvironmentScope.builder()
                            .with(Environment.LOCALE, messages.locale())
                            .with(Environment.TEXT_DIRECTION, direction)
                            .with(Environment.WRITING_MODE, key.mode())
                            .build(localizedView(messages));
                }));
    }

    /// Locale and writing mode determine the layout direction.
    @NotNullByDefault
    private record Layout(Locale locale, WritingMode mode) {}

    /// Builds the responsive application chrome, navigation drawer, and active room router.
    private WidgetSpec localizedView(StudioMessages m) {
        @Nullable var tools = desktop == null ? null : desktop.tools();
        var overlays = ControlsPage.overlays(state);
        var checks = Signal.computed(() -> new MenuChecks(state.isAutomatic(), state.uiFontFamily.get(),
                state.backendId.get(), state.backendAdapterIndex.get()));
        var launcherController = new CommandPaletteController();
        var launcher = launcher(m, launcherController, overlays.reset()::open);
        var navDrawer = Drawer.controlled(state.navDrawerOpen, state.navDrawerOpen::set, m.appTitle(),
                () -> buildRailContent(m, true)).side(DrawerSide.START).extent(268f);

        var compactMode = Signal.ofBoolean(false);
        var compactSignal = Signal.computed(compactMode::get);
        var menus = Switch.of(checks, current -> buildMenuBar(m, current));
        var controls = headerControls(tools, m, launcherController, compactMode);
        var header = buildHeader(state.vertical() ? Box.create() : menus,
                state.vertical() ? Box.create() : controls, m, compactMode);
        var workspace = buildWorkspace(overlays, compactMode);

        Flex body;
        if (state.vertical()) {
            var strip = Box.of(Flex.inline(
                    Switch.of(compactSignal, c -> navToggle(m, c)),
                    menus,
                    Flex.grow(1f, Box.create()),
                    controls).gap(6f).crossAxisAlignment(CrossAxisAlignment.CENTER))
                    .padding(4f, 8f)
                    .background(Signal.computed(() -> Brush.solid(chrome(state.theme.get(), false))));
            var railSlot = Switch.of(compactSignal, c -> c ? Box.create().size(0f, 0f) : collapsibleRail(m, true));
            var center = Flex.block(strip, chromeDivider(true), railSlot,
                    Flex.grow(1f, workspace),
                    chromeDivider(true), buildStatusBar(m))
                    .crossAxisAlignment(CrossAxisAlignment.STRETCH);
            var topTitle = EnvironmentScope.with(Environment.WRITING_MODE, WritingMode.HORIZONTAL_TB, header);
            body = Flex.column(topTitle, Flex.grow(1f, center), utility.promptBar())
                    .crossAxisAlignment(CrossAxisAlignment.STRETCH);
        } else {
            var railSlot = Switch.of(compactSignal, c -> c ? Box.create().size(0f, 0f) : collapsibleRail(m, false));
            var center = Flex.inline(railSlot, Flex.grow(1f, workspace))
                    .crossAxisAlignment(CrossAxisAlignment.STRETCH);
            body = Flex.column(header, Flex.grow(1f, center),
                    chromeDivider(false), buildStatusBar(m), utility.promptBar())
                    .crossAxisAlignment(CrossAxisAlignment.STRETCH);
        }

        // Keep Titlebar, workspace, and status bar stably mounted while hysteresis toggles compact slots.
        WidgetSpec responsiveBody = () -> {
            var widget = body.materialize();
            widget.focusedValue(org.glavo.oruto.core.focus.FocusedValues.GAMEPAD_HINTS, List.of(
                    org.glavo.oruto.core.focus.GamepadHint.of(
                            org.glavo.oruto.spi.controller.UINavigationAction.PAGE_PREV, "Prev Page"),
                    org.glavo.oruto.core.focus.GamepadHint.of(
                            org.glavo.oruto.spi.controller.UINavigationAction.PAGE_NEXT, "Next Page")));
            widget.onNavigation(cx -> {
                if (cx.isDefaultPrevented()) return;
                int step = switch (cx.event().action()) {
                    case PAGE_PREV -> -1;
                    case PAGE_NEXT -> 1;
                    default -> 0;
                };
                if (step == 0) return;
                state.page.set(Math.floorMod(state.page.peek() + step, GalleryState.PAGE_COUNT));
                cx.preventDefault();
                cx.stopPropagation();
            });
            return new CompactObserver(widget, compactMode, () -> {
                if (state.navDrawerOpen.peek()) state.navDrawerOpen.set(false);
            });
        };

        var canvas = Box.of(responsiveBody)
                .background(Signal.computed(() -> Brush.solid(chrome(state.theme.get(), true))))
                .styleConfigurer(s -> s
                        .textOrientation(state.verticalRl() ? TextOrientation.CJK_SMART : TextOrientation.MIXED)
                        .combineDigits(state.verticalRl() ? 2 : 0)
                        .bind(StyleKey.FONT_FAMILY, () -> DemoFonts.familyStack(state.uiFontFamily.get())));
        var dialogSpecs = ControlsPage.overlaySpecs(state, overlays);
        return Stack.of(
                canvas,
                navDrawer,
                dialogSpecs.reset(),
                dialogSpecs.apply(),
                dialogSpecs.drawer(),
                dialogSpecs.preview(),
                launcher,
                Material3Page.snackbar(state),
                Material3Page.sheet(state),
                Material3Page.dialog(state),
                Material3Page.overlays(state));
    }

    /// Reserves divider space only for themes using wireframe separation.
    private WidgetSpec chromeDivider(boolean vertical) {
        return Switch.of(Signal.computed(() -> {
            var current = state.theme.get();
            return current.extension(Material3Tokens.class) != null
                    || (GalleryComponents.isFluent2(current)
                    && current.appearance() != ThemeAppearance.HIGH_CONTRAST);
        }), tonal -> tonal ? Box.create().size(0f, 0f) : GalleryComponents.divider(vertical));
    }

    /// Selects the window canvas or a recessed navigation surface.
    private static Color chrome(Theme theme, boolean canvas) {
        if (GalleryComponents.isFluent2(theme)) return theme.palette().canvas();
        @Nullable var tokens = theme.extension(Material3Tokens.class);
        if (tokens == null) return canvas ? theme.palette().canvas() : theme.palette().surface();
        var colors = tokens.colors();
        boolean dark = theme.appearance() == ThemeAppearance.DARK;
        if (canvas) return dark ? colors.surface() : colors.surfaceContainer();
        return dark ? colors.surfaceContainerLowest() : colors.surfaceContainerLow();
    }

    /// Routes the showcase rooms while keeping workspace mounts stable across compact/wide resizes.
    private WidgetSpec buildWorkspace(ControlsPage.Overlays overlays, org.glavo.oruto.base.reactive.ReadableBooleanSignal compactMode) {
        var host = session.platformHost();
        var activeFontPicker = picker.active();
        var fontOpener = picker.open();
        return Switch.of(state.page, current -> {
            var content = switch (current) {
                case GalleryState.PAGE_DESIGN -> ControlsPage.build(state, overlays,
                        desktop == null ? null : () -> state.openSyncedInspector.run(),
                        desktop == null ? owner -> overlays.preview().open() : desktop.summary());
                case GalleryState.PAGE_TYPOGRAPHY -> TypographyPage.build(state, state::selectLanguage,
                        state::isAutomatic, state::selectUIFont, activeFontPicker, fontOpener,
                        () -> picker.load().accept(state.specimenFontFamily::set));
                case GalleryState.PAGE_DATA -> CollectionsPage.build(state, files, fonts,
                        activeFontPicker, fontOpener, exportChart);
                case GalleryState.PAGE_GRAPHICS -> graphics.get();
                case GalleryState.PAGE_PLATFORM -> PlatformWorkspacePage.build(state, host, session, window,
                        fonts, utility, desktop);
                case GalleryState.PAGE_CATALOG -> WidgetCatalogPage.build(state, fonts, compactMode);
                default -> OverviewPage.build(state, state::selectLanguage, activeFontPicker, fontOpener);
            };
            if (current == GalleryState.PAGE_DATA
                    || current == GalleryState.PAGE_GRAPHICS
                    || current == GalleryState.PAGE_PLATFORM
                    || current == GalleryState.PAGE_CATALOG) {
                return wrapPageTransition(content);
            }
            var staged = ReadableStage.of(STAGE_MAX_WIDTH, content).compactBreakpoint(COMPACT_BREAKPOINT);
            var scroll = state.vertical() ? ScrollView.horizontal(staged) : ScrollView.vertical(staged);
            return wrapPageTransition(scroll.testTag("gallery.workspaceScroll"));
        });
    }

    /// Observes outer shell width with hysteresis so crossing 900dp never remounts Titlebar or workspace.
    @NotNullByDefault
    private static final class CompactObserver extends org.glavo.oruto.core.component.ContainerWidget {
        /// Wrapped shell root widget.
        private final Widget content;
        /// Reactive compact state toggled outside layout commits.
        private final org.glavo.oruto.base.reactive.BooleanSignal compactMode;
        /// Callback invoked when widening exits compact mode (closes transient navigation drawer).
        private final Runnable onExitCompact;
        /// Whether a deferred compact-mode update is already scheduled.
        private boolean pending;

        /// Creates a layout observer wrapping {@code content}.
        CompactObserver(Widget content, org.glavo.oruto.base.reactive.BooleanSignal compactMode, Runnable onExitCompact) {
            this.content = content;
            this.compactMode = compactMode;
            this.onExitCompact = onExitCompact;
            children(content);
        }

        /// Measures {@link #content} unchanged and updates compact mode outside layout with hysteresis.
        @Override
        public org.glavo.oruto.core.layout.LayoutMetrics measure(
                org.glavo.oruto.core.layout.LayoutContext cx,
                org.glavo.oruto.core.layout.BoxConstraints limits) {
            var measured = cx.layout(content, limits, false);
            cx.place(content, 0f, 0f);
            float w = measured.width();
            boolean current = compactMode.peek();
            boolean next = current ? w < COMPACT_EXIT_WIDTH : w < COMPACT_ENTER_WIDTH;
            if (next != current && !pending && isMounted()) {
                pending = true;
                runtime().scheduleAfterCommit(() -> {
                    pending = false;
                    if (!isMounted()) return;
                    compactMode.set(next);
                    if (!next) onExitCompact.run();
                });
            }
            return measured;
        }
    }

    /// Applies compositor-driven fade and subtle directional slide on room switches.
    private WidgetSpec wrapPageTransition(WidgetSpec room) {
        Edge enterEdge = state.verticalRl() ? Edge.LEFT : state.vertical() ? Edge.RIGHT : Edge.BOTTOM;
        var enter = PresenceTransition.fade()
                .combinedWith(PresenceTransition.slide(enterEdge, 12f))
                .withTransition(new TweenTransition(180_000_000L, Easing.EASE_OUT));
        var exit = PresenceTransition.fade()
                .withTransition(new TweenTransition(110_000_000L, Easing.EASE_IN));
        return Box.of(room).transition(enter, exit);
    }

    /// Smoothly expands and collapses the wide desktop sidebar rail using spring-driven sizing.
    private WidgetSpec collapsibleRail(StudioMessages m, boolean vertical) {
        Edge slideEdge = state.verticalRl() ? Edge.RIGHT : Edge.LEFT;
        var railTransition = PresenceTransition.fade()
                .combinedWith(PresenceTransition.slide(slideEdge, 16f))
                .withSpring(SpringSpec.SNAPPY);
        var branch = Switch.of(Signal.computed(state.sidebarExpanded::get), expanded -> {
            if (!expanded) return Box.create().size(0f, 0f);
            WidgetSpec pane = vertical
                    ? Flex.block(buildRail(m), chromeDivider(true)).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                    : Flex.inline(buildRail(m), chromeDivider(true)).crossAxisAlignment(CrossAxisAlignment.STRETCH);
            return Box.of(pane).transition(railTransition, railTransition);
        });
        return AnimatedSize.of(branch).spring(SpringSpec.SNAPPY);
    }

    /// Builds the navigation toggle button (drawer on compact viewports, collapsible rail on wide ones).
    private WidgetSpec navToggle(StudioMessages m, boolean compact) {
        return headerButton(() -> GalleryIcons.Icon.MENU, m.navDrawerOpen(), () -> {
            if (compact) {
                state.navDrawerOpen.set(!state.navDrawerOpen.peek());
            } else {
                state.sidebarExpanded.set(!state.sidebarExpanded.peek());
            }
        }, null, "gallery.navToggle");
    }

    /// Preferences that invalidate the immutable menu descriptors.
    @NotNullByDefault
    private record MenuChecks(boolean automatic, String family, String backend, @Nullable Integer adapterIndex) {}

    /// Marks the automatic choice independently of the resolved locale.
    private MenuItem languageItem(String label, @Nullable Locale locale, MenuChecks checks) {
        boolean checked = checks.automatic() ? locale == null : state.locale.peek().equals(locale);
        return MenuItem.checkbox(label, checked, () -> state.selectLanguage(locale));
    }

    /// Builds the application menus for the current locale and preferences.
    private MenuBar buildMenuBar(StudioMessages m, MenuChecks checks) {
        var viewItems = new ArrayList<MenuItem>();
        viewItems.add(MenuItem.submenu(m.menuLanguage(), List.of(
                languageItem(m.menuAutomatic(), null, checks),
                MenuItem.separator(),
                languageItem("English", Locale.ENGLISH, checks),
                languageItem("简体中文", Locale.SIMPLIFIED_CHINESE, checks),
                languageItem("日本語", Locale.JAPANESE, checks),
                languageItem("العربية", Locale.forLanguageTag("ar"), checks),
                languageItem("ᠮᠣᠩᠭᠣᠯ ᠪᠢᠴᠢᠭ", Locale.forLanguageTag("mn-Mong"), checks))));
        viewItems.add(MenuItem.submenu(m.menuFont(), List.of(
                MenuItem.checkbox(m.fontSystemDefault(), checks.family().equals("system-ui"),
                        () -> state.selectUIFont("system-ui")),
                MenuItem.separator(),
                MenuItem.checkbox(m.fontSans(), checks.family().equals("sans-serif"),
                        () -> state.selectUIFont("sans-serif")),
                MenuItem.checkbox(m.fontSerif(), checks.family().equals("serif"),
                        () -> state.selectUIFont("serif")),
                MenuItem.checkbox(m.fontMono(), checks.family().equals("monospace"),
                        () -> state.selectUIFont("monospace")),
                MenuItem.separator(),
                MenuItem.of(m.fontLoadFile(), () -> picker.load().accept(primary -> {
                    state.specimenFontFamily.set(primary);
                    state.page.set(GalleryState.PAGE_TYPOGRAPHY);
                })),
                MenuItem.of(m.fontBrowseAll(), () -> state.page.set(GalleryState.PAGE_TYPOGRAPHY)))));
        if (desktop != null) {
            viewItems.add(MenuItem.separator());
            viewItems.add(MenuItem.of(m.mwOpen(), () -> state.openSyncedInspector.run()));
        }
        var fileItems = new ArrayList<MenuItem>();
        fileItems.add(MenuItem.of(m.menuOpenDoc(), () -> files.choose(false)));
        fileItems.add(MenuItem.of(m.menuSaveDoc(), () -> files.choose(true)));
        if (desktop != null) fileItems.add(MenuItem.of(m.menuExportPdf(), desktop.exportPDF()));
        fileItems.add(MenuItem.separator());
        fileItems.add(MenuItem.of(m.menuResetState(), state::resetSettingsForm));
        if (desktop != null) {
            fileItems.add(MenuItem.separator());
            fileItems.add(MenuItem.of(m.menuQuit(), desktop.quit()));
        }
        var rendererChoices = renderers.options().apply(checks.backend());
        @Nullable var activeRenderer = resolveActiveBackend(rendererChoices, checks.backend(), checks.adapterIndex());
        return MenuBar.of(List.of(
                new MenuBarMenu(m.menuFile(), fileItems),
                new MenuBarMenu(m.menuView(), viewItems),
                new MenuBarMenu(m.menuRenderer(), rendererChoices.stream().map(option ->
                        MenuItem.checkbox(state.backendLabel(option), Objects.equals(option, activeRenderer),
                                () -> selectRenderer(option, () -> {}))).toList()),
                new MenuBarMenu(m.menuHelp(), List.of(
                        MenuItem.of(m.menuShortcuts(), () -> state.page.set(GalleryState.PAGE_DESIGN))))));
    }

    /// Quick actions share the menu bar's density and writing direction.
    private WidgetSpec headerControls(@Nullable DevToolsSession tools, StudioMessages m,
                                      CommandPaletteController launcher,
                                      org.glavo.oruto.base.reactive.ReadableBooleanSignal compactMode) {
        var placement = state.verticalRl() ? TooltipPlacement.LEFT
                : state.vertical() ? TooltipPlacement.RIGHT : TooltipPlacement.BOTTOM;
        Supplier<GalleryIcons.Icon> themeIcon = () -> switch (state.theme.get().appearance()) {
            case DARK -> GalleryIcons.Icon.MOON;
            case HIGH_CONTRAST -> GalleryIcons.Icon.CONTRAST;
            case LIGHT -> GalleryIcons.Icon.SUN;
        };
        var appearance = headerButton(themeIcon, m.menuTheme(), () -> {
            var next = state.theme.peek().appearance() == ThemeAppearance.DARK
                    ? Spectrum2Appearance.LIGHT : Spectrum2Appearance.DARK;
            state.selectAppearance(next);
        }, null, "gallery.theme");
        var items = new ArrayList<WidgetSpec>();
        items.add(Tooltip.of(IconButton.of(StandardIcon.SEARCH, m.cmdPalette(), launcher::open)
                .size(ControlSize.S), m.cmdPalette()).shortcut("Ctrl+K").placement(placement));
        if (state.isChinese()) {
            Supplier<String> writing = () -> m.writingMode() + " · "
                    + (state.verticalRl() ? m.writingVerticalRl() : m.writingHorizontal());
            var toggle = headerButton(() -> state.verticalRl()
                    ? GalleryIcons.Icon.WRITING_VERTICAL : GalleryIcons.Icon.WRITING_HORIZONTAL,
                    writing.get(), () -> state.setChineseVertical(!state.verticalRl()),
                    Signal.computedBoolean(state::verticalRl), null);
            items.add(Tooltip.of(toggle, Signal.computed(writing)).placement(placement));
        }
        items.add(AppearanceStudio.build(state, this::followSystem, picker, placement));
        items.add(Tooltip.of(appearance, Signal.computed(() -> {
            String mode = GalleryState.appearanceLabel(state.effectiveAppearance.get(), m);
            String detail = state.followSystem.get() ? m.followSystem() + " (" + mode + ")" : mode;
            return m.menuTheme() + " · " + detail;
        })).placement(placement));

        Supplier<GalleryIcons.Icon> densityIcon = () -> switch (state.density.get()) {
            case COMPACT -> GalleryIcons.Icon.DENSITY_COMPACT;
            case COMFORTABLE -> GalleryIcons.Icon.DENSITY_COMFORTABLE;
            case TOUCH -> GalleryIcons.Icon.DENSITY_TOUCH;
        };
        var density = headerButton(densityIcon, m.menuDensity(), () -> {
            var next = switch (state.density.peek()) {
                case COMPACT -> Density.COMFORTABLE;
                case COMFORTABLE -> Density.TOUCH;
                case TOUCH -> Density.COMPACT;
            };
            state.density.set(next);
            state.statusMessage.set(m.menuDensity() + " · " + densityLabel(next, m));
        }, null, "gallery.density");
        var densitySlot = Switch.of(Signal.computed(compactMode::get), c -> c
                ? Box.create().size(0f, 0f)
                : Tooltip.of(density, Signal.computed(
                        () -> m.menuDensity() + " · " + densityLabel(state.density.get(), m)))
                        .placement(placement));
        items.add(densitySlot);
        if (tools != null) {
            var inspector = headerButton(() -> GalleryIcons.Icon.INSPECTOR, m.inspector(), tools::toggle,
                    Signal.computedBoolean(() -> tools.state().open().get()), null);
            items.add(Tooltip.of(inspector, m.inspector()).shortcut("F12").placement(placement));
        }
        return Flex.inline(items).gap(2f).crossAxisAlignment(CrossAxisAlignment.CENTER);
    }

    /// Localized density shown by the tooltip and status bar.
    private static String densityLabel(Density density, StudioMessages m) {
        return switch (density) {
            case COMPACT -> m.compact();
            case COMFORTABLE -> m.comfortable();
            case TOUCH -> m.touch();
        };
    }

    /// Separates utilities from right-hand native caption controls only.
    @NotNullByDefault
    private record HeaderTrailing(ReadableSignal<Theme> theme, WidgetSpec controls) implements View {
        /// Places the separator beside right-aligned caption controls.
        @Override
        public WidgetSource build(BuildContext cx) {
            if (!cx.environment().get(PlatformEtiquette.KEY).windowControlsOnRight()) return controls;
            var separator = Box.create().size(1f, 16f)
                    .background(Signal.computed(() -> Brush.solid(
                            theme.get().extension(Material3Tokens.class) == null
                                    ? theme.get().palette().borderSubtle() : Color.TRANSPARENT)));
            return Flex.row(controls, separator).gap(4f).crossAxisAlignment(CrossAxisAlignment.CENTER);
        }
    }

    /// Uses native caption integration when available and shows a drawer toggle when compact.
    private WidgetSpec buildHeader(WidgetSpec menus, WidgetSpec trailing, StudioMessages m,
                                   org.glavo.oruto.base.reactive.ReadableBooleanSignal compactMode) {
        WidgetSpec emblem = () -> GalleryIcons.brandEmblem(24f);
        var brand = Flex.row(emblem, GalleryComponents.text(state.theme, m.appTitle(), 14f, 700, false).maxLines(1))
                .gap(8f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER);
        WidgetSpec leading = Switch.of(Signal.computed(compactMode::get), compact -> {
            if (state.vertical()) {
                return compact
                        ? Flex.row(navToggle(m, true), brand).gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                        : brand;
            }
            if (compact) {
                return Flex.row(navToggle(m, true), brand).gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER);
            }
            return Flex.row(
                    navToggle(m, false),
                    Box.of(brand).paddingInline(6f),
                    Box.create().size(1f, 18f).background(Signal.computed(() -> Brush.solid(
                            state.theme.get().extension(Material3Tokens.class) == null
                                    ? state.theme.get().palette().borderSubtle() : Color.TRANSPARENT))),
                    menus)
                    .gap(10f)
                    .crossAxisAlignment(CrossAxisAlignment.CENTER);
        });

        @Nullable var capability = window.queryCapability(TitlebarCapability.class);
        if (capability != null) {
            var utilities = state.vertical() ? trailing : new HeaderTrailing(state.theme, trailing);
            return Titlebar.of("").bind(capability).leading(leading).trailing(utilities)
                    .onClose(session.platformHost().eventLoop()::requestExit);
        }

        var bar = Box.of(
                Flex.row(leading, Flex.grow(1f, Box.create()), trailing)
                        .gap(12f)
                        .crossAxisAlignment(CrossAxisAlignment.CENTER))
                .padding(14f, 8f)
                .background(Signal.computed(() -> Brush.solid(chrome(state.theme.get(), false))));
        return Flex.block(bar, chromeDivider(false)).crossAxisAlignment(CrossAxisAlignment.STRETCH);
    }

    /// Builds the persistent wide sidebar rail with six curated destinations.
    private WidgetSpec buildRail(StudioMessages m) {
        return Box.of(buildRailContent(m, false))
                .width(state.vertical() ? 268f : 220f)
                .padding(12f, 14f)
                .background(Signal.computed(() -> Brush.solid(chrome(state.theme.get(), false))));
    }

    /// Builds the grouped navigation items and renderer selector shared by the rail and compact drawer.
    private WidgetSpec buildRailContent(StudioMessages m, boolean inDrawer) {
        var navContent = Flex.block(
                navGroup(m.navDiscover(), List.of(
                        new NavSpec(GalleryState.PAGE_OVERVIEW, GalleryIcons.Icon.OVERVIEW, m.navOverview()),
                        new NavSpec(GalleryState.PAGE_CATALOG, GalleryIcons.Icon.CATALOG, m.navCatalog()),
                        new NavSpec(GalleryState.PAGE_DESIGN, GalleryIcons.Icon.CONTROLS, m.navControls()),
                        new NavSpec(GalleryState.PAGE_TYPOGRAPHY, GalleryIcons.Icon.TYPOGRAPHY, m.navTypography())),
                        inDrawer),
                navGroup(m.navWorkspaces(), List.of(
                        new NavSpec(GalleryState.PAGE_DATA, GalleryIcons.Icon.DATA, m.navData()),
                        new NavSpec(GalleryState.PAGE_GRAPHICS, GalleryIcons.Icon.GRAPHICS, m.navGraphics()),
                        new NavSpec(GalleryState.PAGE_PLATFORM, GalleryIcons.Icon.PLATFORM, m.navPlatform())),
                        inDrawer))
                .gap(8f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH);

        var footer = Flex.block(
                chromeDivider(state.vertical() && !inDrawer),
                GalleryComponents.text(state.theme, m.menuRenderer(), 10.5f, 700, true).maxLines(1),
                backendControl())
                .gap(8f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH);

        if (inDrawer) {
            // Drawer already wraps its body in a ScrollView; avoid nesting an unbounded inner ScrollView.
            return Flex.block(navContent, footer).gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH);
        }
        var navScroll = state.vertical() ? ScrollView.horizontal(navContent) : ScrollView.vertical(navContent);
        if (state.vertical()) {
            return Flex.row(Flex.grow(1f, navScroll), footer)
                    .gap(10f)
                    .crossAxisAlignment(CrossAxisAlignment.STRETCH);
        }
        return Flex.block(Flex.grow(1f, navScroll), footer)
                .gap(10f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH);
    }

    /// Descriptor for one sidebar navigation destination.
    @NotNullByDefault
    private record NavSpec(int page, GalleryIcons.Icon icon, String label) {}

    /// Builds a grouped sidebar navigation section.
    private WidgetSpec navGroup(String caption, List<NavSpec> specs, boolean closeDrawerOnClick) {
        var list = new ArrayList<WidgetSpec>(specs.size() + 1);
        list.add(Box.of(GalleryComponents.text(state.theme, caption, 10f, 700, true).maxLines(1))
                .padding(10f, 6f));
        for (var spec : specs) {
            var selected = Signal.computed(() -> state.page.get() == spec.page());
            list.add(new GalleryComponents.NavItem(selected, spec.icon(), spec.label(), () -> {
                state.page.set(spec.page());
                if (closeDrawerOnClick) state.navDrawerOpen.set(false);
                state.statusMessage.set(state.messages().opened(spec.label()));
            }, "gallery.page." + spec.page()));
        }
        return Flex.block(list).gap(2f).crossAxisAlignment(CrossAxisAlignment.STRETCH);
    }

    /// Builds the quiet bottom status strip reporting live status, mirroring state, active UI font, and locale.
    private WidgetSpec buildStatusBar(StudioMessages m) {
        var left = GalleryComponents.boundText(state.theme, () -> state.statusMessage.get().isEmpty()
                ? m.ready() : state.statusMessage.get(), 11.5f, 400, true).maxLines(1);

        var rightItems = new ArrayList<WidgetSpec>();
        if (state.mirroring) {
            rightItems.add(Text.of(Signal.computed(() -> {
                int v = state.viewers.get();
                int c = state.controllers.get();
                return v + c == 0 ? "" : m.mirror(v, c);
            })).maxLines(1).fontSize(11.5f).fontWeight(600).color(Color.argb8(0xffe04b38)));
        }
        rightItems.add(GalleryComponents.boundText(state.theme, state::uiFontDisplayLabel, 11.5f, 500, true).maxLines(1));
        rightItems.add(GalleryComponents.text(state.theme, "·", 11.5f, 400, true));
        rightItems.add(GalleryComponents.boundText(state.theme, () -> {
            var loc = state.locale.get();
            String dir = loc.getScript().equals("Mong") ? "V-LR" : state.messages().isRightToLeft() ? "RTL" : "LTR";
            return loc.toLanguageTag() + " " + dir;
        }, 11.5f, 500, true).maxLines(1));

        return Box.of(
                Flex.inline(
                        Flex.grow(1f, left),
                        Flex.inline(rightItems).gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER))
                        .gap(10f)
                        .crossAxisAlignment(CrossAxisAlignment.CENTER))
                .padding(16f, 6f)
                .background(Signal.computed(() -> Brush.solid(chrome(state.theme.get(), false))));
    }

    /// Matches the small menu targets using Gallery's custom vector artwork.
    private static WidgetSpec headerButton(Supplier<GalleryIcons.Icon> icon, String name, Runnable action,
                                           @Nullable ReadableBooleanSignal selected, @Nullable String testTag) {
        return () -> {
            var button = IconButtonWidget.custom((canvas, bounds, tint, stroke) ->
                    GalleryIcons.paint(canvas, icon.get(), bounds, tint, stroke), name, action).size(ControlSize.S);
            if (selected != null) button.selected(selected);
            if (testTag != null) button.testTag(testTag);
            return button;
        };
    }

    /// Provides searchable commands for all six rooms, key sub-tabs, preferences, and window actions.
    private CommandPalette launcher(StudioMessages m, CommandPaletteController controller, Runnable reset) {
        var commands = new ArrayList<CommandItem>();
        var rooms = List.of(m.navOverview(), m.navControls(), m.navTypography(),
                m.navData(), m.navGraphics(), m.navPlatform(), m.navCatalog());
        for (int i = 0; i < rooms.size(); i++) {
            int page = i;
            commands.add(CommandItem.of("page-" + page, rooms.get(page), () -> state.page.set(page))
                    .withGroup(m.cmdNavigate()).withIcon(StandardIcon.CHEVRON_RIGHT));
        }
        // Widget Catalog category and direct control detail jumps.
        var catalogCategories = WidgetCatalogRegistry.CatalogCategory.values();
        for (int i = 0; i < catalogCategories.length; i++) {
            var cat = catalogCategories[i];
            int tab = i;
            commands.add(CommandItem.of("catalog-cat-" + cat.id(),
                    m.navCatalog() + " · " + cat.label(m),
                    () -> state.openRoomAndTab(GalleryState.PAGE_CATALOG, tab))
                    .withGroup(m.navCatalog())
                    .withKeywords(cat.id(), "catalog")
                    .withIcon(StandardIcon.CHEVRON_RIGHT));
        }
        for (var entry : WidgetCatalogRegistry.entries()) {
            commands.add(CommandItem.of("catalog-entry-" + entry.id(),
                    m.navCatalog() + " · " + entry.apiName(),
                    () -> {
                        state.catalogCategory.set(entry.category().id());
                        state.catalogSelectedId.set(entry.id());
                        state.catalogCompareMode.set(false);
                        state.page.set(GalleryState.PAGE_CATALOG);
                    })
                    .withGroup(m.navCatalog() + " · " + entry.category().label(m))
                    .withKeywords(entry.id(), entry.title().apply(m), entry.apiName())
                    .withIcon(StandardIcon.CHEVRON_RIGHT));
        }
        // Direct sub-tab jumps keep deep destinations one keystroke away.
        commands.add(CommandItem.of("tab-material3", m.m3Tab(),
                () -> state.openRoomAndTab(GalleryState.PAGE_DESIGN, GalleryState.DESIGN_TAB_MATERIAL3))
                .withGroup(m.navControls()).withIcon(StandardIcon.CHEVRON_RIGHT));
        commands.add(CommandItem.of("tab-slivers", m.coTabSlivers(),
                () -> state.openRoomAndTab(GalleryState.PAGE_DATA, GalleryState.DATA_TAB_SLIVERS))
                .withGroup(m.navData()).withIcon(StandardIcon.CHEVRON_RIGHT));
        commands.add(CommandItem.of("tab-board", m.coTabBoard(), () -> {
            state.dataWorkspaceMode.set(0);
            state.openRoomAndTab(GalleryState.PAGE_DATA, GalleryState.DATA_TAB_WORKSPACE);
        }).withGroup(m.navData()).withIcon(StandardIcon.CHEVRON_RIGHT));
        commands.add(CommandItem.of("tab-stream", m.coTabStream(), () -> {
            state.dataWorkspaceMode.set(1);
            state.openRoomAndTab(GalleryState.PAGE_DATA, GalleryState.DATA_TAB_WORKSPACE);
        }).withGroup(m.navData()).withIcon(StandardIcon.CHEVRON_RIGHT));
        commands.add(CommandItem.of("tab-editor", m.navEditor(),
                () -> state.openRoomAndTab(GalleryState.PAGE_DATA, GalleryState.DATA_TAB_EDITOR))
                .withGroup(m.navData()).withIcon(StandardIcon.CHEVRON_RIGHT));
        commands.add(CommandItem.of("tab-charts", m.navCharts(),
                () -> state.openRoomAndTab(GalleryState.PAGE_DATA, GalleryState.DATA_TAB_CHARTS))
                .withGroup(m.navData()).withIcon(StandardIcon.CHEVRON_RIGHT));
        commands.add(CommandItem.of("tab-3d", m.grTabStudio(),
                () -> state.openRoomAndTab(GalleryState.PAGE_GRAPHICS, GalleryState.GRAPHICS_TAB_STUDIO))
                .withGroup(m.navGraphics()).withIcon(StandardIcon.CHEVRON_RIGHT));
        commands.add(CommandItem.of("tab-glass", m.grTabGlass(),
                () -> state.openRoomAndTab(GalleryState.PAGE_GRAPHICS, GalleryState.GRAPHICS_TAB_GLASS))
                .withGroup(m.navGraphics()).withIcon(StandardIcon.CHEVRON_RIGHT));
        commands.add(CommandItem.of("tab-codecs", m.grTabCodecs(),
                () -> state.openRoomAndTab(GalleryState.PAGE_GRAPHICS, GalleryState.GRAPHICS_TAB_CODECS))
                .withGroup(m.navGraphics()).withIcon(StandardIcon.CHEVRON_RIGHT));
        commands.add(CommandItem.of("tab-webview", m.navWebview(),
                () -> state.openRoomAndTab(GalleryState.PAGE_PLATFORM, GalleryState.PLATFORM_TAB_WEBVIEW))
                .withGroup(m.navPlatform()).withIcon(StandardIcon.CHEVRON_RIGHT));
        commands.add(CommandItem.of("tab-terminal", m.navTerminal(),
                () -> state.openRoomAndTab(GalleryState.PAGE_PLATFORM, GalleryState.PLATFORM_TAB_TERMINAL))
                .withGroup(m.navPlatform()).withIcon(StandardIcon.CHEVRON_RIGHT));
        commands.add(CommandItem.of("tab-media", m.navMedia(),
                () -> state.openRoomAndTab(GalleryState.PAGE_PLATFORM, GalleryState.PLATFORM_TAB_MEDIA))
                .withGroup(m.navPlatform()).withIcon(StandardIcon.CHEVRON_RIGHT));
        if (desktop != null) {
            commands.add(CommandItem.of("tab-desktop", m.navDesktop(),
                    () -> state.openRoomAndTab(GalleryState.PAGE_PLATFORM, GalleryState.PLATFORM_TAB_DESKTOP))
                    .withGroup(m.navPlatform()).withIcon(StandardIcon.CHEVRON_RIGHT));
        }

        for (var pack : GalleryState.ThemePack.values()) {
            commands.add(CommandItem.of("pack-" + pack.name(), pack.label(m), () -> state.themePack.set(pack))
                    .withGroup(m.menuTheme()).withKeywords(pack.name()));
        }
        commands.add(CommandItem.of("system", m.followSystem(), this::followSystem)
                .withGroup(m.menuTheme()));
        for (var appearance : Spectrum2Appearance.values()) {
            String label = GalleryState.appearanceLabel(appearance, m);
            commands.add(CommandItem.of(appearance.name(), label, () -> state.selectAppearance(appearance))
                    .withGroup(appearance == Spectrum2Appearance.DARKEST ? m.themeSpectrum() : m.menuTheme()));
        }
        for (var accent : Spectrum2Accent.values()) {
            commands.add(CommandItem.of("accent-" + accent.name(), GalleryState.accentLabel(accent, m),
                    () -> state.selectAccent(accent)).withGroup(m.themeSpectrum() + " · " + m.ctColorPicker())
                    .withKeywords(accent.name(), "spectrum2"));
        }
        for (var density : Density.values()) {
            commands.add(CommandItem.of(density.name(), densityLabel(density, m),
                    () -> state.density.set(density)).withGroup(m.menuDensity()));
        }
        commands.add(CommandItem.of("writing", m.menuChineseVertical(),
                () -> state.setChineseVertical(!state.verticalRl())).withGroup(m.menuView()));
        commands.add(CommandItem.of("automatic", m.menuAutomatic(), () -> state.selectLanguage(null))
                .withGroup(m.menuLanguage()));
        for (var locale : StudioMessages.supportedLocales()) {
            String label = GalleryState.languageLabel(locale);
            commands.add(CommandItem.of(locale.toLanguageTag(), label, () -> state.selectLanguage(locale))
                    .withKeywords(locale.toLanguageTag()).withGroup(m.menuLanguage()));
        }
        for (var option : renderers.options().apply(state.backendId.peek())) {
            commands.add(CommandItem.of("renderer-" + option.id(), state.backendLabel(option),
                    () -> selectRenderer(option, () -> {})).withGroup(m.menuRenderer()).withKeywords(option.id()));
        }
        if (desktop != null) {
            @Nullable var tools = desktop.tools();
            if (tools != null) commands.add(CommandItem.of("inspector", m.menuDevtools(), "F12", tools::toggle)
                    .withGroup(m.cmdTools()));
            commands.add(CommandItem.of("export-pdf", m.menuExportPdf(), desktop.exportPDF()).withGroup(m.cmdTools()));
            commands.add(CommandItem.of("synced-inspector", m.mwOpen(), () -> state.openSyncedInspector.run())
                    .withGroup(m.cmdTools()));
        }
        commands.add(CommandItem.of("reset-form", m.menuResetState(), reset).withGroup(m.cmdTools()));
        return CommandPalette.of(controller, Signal.of(List.copyOf(commands)))
                .placeholder(m.cmdSearch())
                .emptyText(m.cmdEmpty())
                .registerShortcut(true);
    }
}
