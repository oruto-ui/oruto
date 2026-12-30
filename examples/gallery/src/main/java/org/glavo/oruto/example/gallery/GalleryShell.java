package org.glavo.oruto.example.gallery;

import org.glavo.oruto.core.widgets.BreakpointSwitchWidget;
import org.glavo.oruto.core.widgets.ReadableStageWidget;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorManagementPolicy;
import org.glavo.oruto.base.color.ToneMappingMode;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.EnvironmentProvider;
import org.glavo.oruto.core.component.SwitchWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.host.WindowHostSession;
import org.glavo.oruto.core.host.WindowManager;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexItemWidget;
import org.glavo.oruto.core.widgets.RowWidget;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.glavo.oruto.core.widgets.StackWidget;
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
import org.glavo.oruto.theme.spectrum2.Spectrum2Accent;
import org.glavo.oruto.theme.spectrum2.Spectrum2Appearance;
import org.glavo.oruto.widgets.ComboBoxWidget;
import org.glavo.oruto.widgets.CommandItem;
import org.glavo.oruto.widgets.CommandPaletteWidget;
import org.glavo.oruto.widgets.DrawerWidget;
import org.glavo.oruto.widgets.DrawerSide;
import org.glavo.oruto.widgets.IconButtonWidget;
import org.glavo.oruto.widgets.MenuBarWidget;
import org.glavo.oruto.widgets.MenuBarMenu;
import org.glavo.oruto.widgets.MenuItem;
import org.glavo.oruto.widgets.TitlebarWidget;
import org.glavo.oruto.widgets.ToastHostWidget;
import org.glavo.oruto.widgets.TooltipWidget;
import org.glavo.oruto.widgets.TooltipPlacement;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.Density;
import org.glavo.oruto.theme.PlatformEtiquette;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Responsive gallery shell, commands, Appearance Studio, and six-room routing for a single window.
@NotNullByDefault
record GalleryShell(GalleryState state, WindowHostSession session, WindowSurface window, DemoFonts fonts,
                    CaptureUtility utility, EditorPage.FileActions files, FontActions picker,
                    Renderers renderers, @Nullable DesktopActions desktop,
                    Supplier<Widget> graphics, Consumer<Scene> exportChart) {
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
    private Widget backendControl() {
        var options = Signal.computed(() -> renderers.options().apply(state.backendId.get()));
        return SwitchWidget.of(options, choices -> choices.size() == 1
                ? GalleryComponents.badge(() -> state.backendLabel(choices.getFirst()), GalleryComponents.Tone.INFORMATIVE)
                : buildBackendCombo(choices));
    }

    /// Restores the focused editor after a pointer-driven handoff.
    private Widget buildBackendCombo(@Unmodifiable List<BackendOption> choices) {
        var selected = Signal.computed(() -> {
            String id = state.backendId.get();
            @Nullable Integer index = state.backendAdapterIndex.get();
            if (index != null) {
                for (var option : choices) {
                    if (option.id().equals(id) && option.adapter() != null
                            && option.adapter().adapterIndex() == index) {
                        return option;
                    }
                }
            }
            for (var option : choices) {
                if (option.id().equals(id)) return option;
            }
            return choices.getLast();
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
    }

    /// Retains the gallery model while rebuilding localized controls.
    Widget view() {
        applySystemTheme(session.systemAppearance());
        session.setAppearanceListener(this::applySystemTheme);

        var shell = Signal.computed(() -> {
            var locale = state.locale.get();
            state.chineseVertical.get();
            return new Layout(locale, state.writingMode());
        });
        return ToastHostWidget.of(state.toasts, SwitchWidget.of(shell, key -> localizedView(StudioMessages.forLocale(key.locale()))));
    }

    /// Locale and writing mode determine the layout direction.
    @NotNullByDefault
    private record Layout(Locale locale, WritingMode mode) {}

    /// Builds the responsive application chrome, navigation drawer, and active room router.
    private Widget localizedView(StudioMessages m) {
        @Nullable var tools = desktop == null ? null : desktop.tools();
        var overlays = ControlsPage.overlays(state);
        var checks = Signal.computed(() -> new MenuChecks(state.isAutomatic(), state.uiFontFamily.get(),
                state.backendId.get()));
        var launcher = launcher(m, overlays.reset()::open);
        var navDrawer = DrawerWidget.controlled(m.appTitle(), state.navDrawerOpen, state.navDrawerOpen::set,
                () -> buildRailContent(m, true)).side(DrawerSide.START).extent(268f);

        var responsiveBody = BreakpointSwitchWidget.ofCompact(COMPACT_BREAKPOINT, compact -> {
            // Create menus per responsive branch so switching compact/wide never re-attaches a live child.
            var menus = SwitchWidget.of(checks, current -> buildMenuBar(m, current));
            var controls = headerControls(tools, m, launcher, compact);
            var header = buildHeader(state.vertical() ? BoxWidget.create() : menus,
                    state.vertical() ? BoxWidget.create() : controls, m, compact);
            var workspace = buildWorkspace(m, overlays, compact);
            var body = ColumnWidget.create().crossAxisAlignment(CrossAxisAlignment.STRETCH);
            if (state.vertical()) {
                var stripItems = new ArrayList<Widget>();
                if (compact) stripItems.add(navToggle(m));
                stripItems.add(menus);
                stripItems.add(FlexItemWidget.grow(1).applyTo(BoxWidget.create()));
                stripItems.add(controls);
                var strip = BoxWidget.create().child(FlexWidget.create(FlexDirection.INLINE).gap(6f)
                        .crossAxisAlignment(CrossAxisAlignment.CENTER).children(stripItems.toArray(Widget[]::new)));
                strip.style(s -> s.paddingBlock(8f).paddingInline(4f)
                        .bind(StyleKey.BACKGROUND, () -> Brush.solid(chrome(strip, false))));
                var center = FlexWidget.create(FlexDirection.BLOCK).crossAxisAlignment(CrossAxisAlignment.STRETCH);
                if (compact) {
                    center.children(strip, chromeDivider(true),
                            FlexItemWidget.grow(1).applyTo(workspace),
                            chromeDivider(true), buildStatusBar(m));
                } else {
                    center.children(strip, chromeDivider(true), buildRail(m),
                            chromeDivider(true), FlexItemWidget.grow(1).applyTo(workspace),
                            chromeDivider(true), buildStatusBar(m));
                }
                var topTitle = new EnvironmentProvider(
                        Environment.empty().with(Environment.WRITING_MODE, WritingMode.HORIZONTAL_TB), header);
                body.children(topTitle, FlexItemWidget.grow(1).applyTo(center), utility.promptBar());
            } else {
                var center = compact
                        ? workspace
                        : FlexWidget.create(FlexDirection.INLINE).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                                buildRail(m), chromeDivider(true), FlexItemWidget.grow(1).applyTo(workspace));
                body.children(header, FlexItemWidget.grow(1).applyTo(center),
                        chromeDivider(false), buildStatusBar(m), utility.promptBar());
            }
            body.onNavigation(cx -> {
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
            return body;
        });

        var canvas = BoxWidget.create().child(responsiveBody);
        canvas.style(s -> s
                .textOrientation(state.verticalRl() ? TextOrientation.CJK_SMART : TextOrientation.MIXED)
                .combineDigits(state.verticalRl() ? 2 : 0)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(chrome(canvas, true)))
                .bind(StyleKey.FONT_FAMILY, () -> DemoFonts.familyStack(state.uiFontFamily.get())));
        var shell = StackWidget.create().children(canvas, navDrawer, overlays.reset(), overlays.apply(), overlays.drawer(),
                overlays.preview(), launcher, Material3Page.snackbar(state), Material3Page.sheet(state),
                Material3Page.dialog(state));
        launcher.registerShortcut(shell);
        return shell;
    }

    /// Reserves divider space only for themes using wireframe separation.
    private Widget chromeDivider(boolean vertical) {
        return SwitchWidget.of(Signal.computed(() -> state.theme.get().extension(Material3Tokens.class) != null),
                tonal -> tonal ? BoxWidget.create().size(0f, 0f) : GalleryComponents.divider(vertical));
    }

    /// Selects the window canvas or a recessed navigation surface.
    private static Color chrome(Widget widget, boolean canvas) {
        var theme = Theme.from(widget.environment());
        @Nullable var tokens = GalleryComponents.m3Tokens(widget.environment());
        if (tokens == null) return canvas ? theme.palette().canvas() : theme.palette().surface();
        var colors = tokens.colors();
        boolean dark = theme.appearance() == ThemeAppearance.DARK;
        if (canvas) return dark ? colors.surface() : colors.surfaceContainer();
        return dark ? colors.surfaceContainerLowest() : colors.surfaceContainerLow();
    }

    /// Routes the six showcase rooms, wrapping scrollable rooms in a centered ContentStage.
    private Widget buildWorkspace(StudioMessages m, ControlsPage.Overlays overlays, boolean compact) {
        var host = session.platformHost();
        var activeFontPicker = picker.active();
        var fontOpener = picker.open();
        return SwitchWidget.of(state.page, current -> {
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
                default -> OverviewPage.build(state, state::selectLanguage, activeFontPicker, fontOpener);
            };
            if (current == GalleryState.PAGE_DATA
                    || current == GalleryState.PAGE_GRAPHICS
                    || current == GalleryState.PAGE_PLATFORM) {
                return content;
            }
            var staged = ReadableStageWidget.of(STAGE_MAX_WIDTH, content).compact(compact);
            var scroll = ScrollViewWidget.of(staged);
            scroll.testTag("gallery.workspaceScroll");
            return state.vertical() ? scroll.fitHeight(true) : scroll.fitWidth(true);
        });
    }

    /// Builds the compact navigation drawer toggle button.
    private IconButtonWidget navToggle(StudioMessages m) {
        var button = headerButton(() -> GalleryIcons.Icon.MENU, m.navDrawerOpen(),
                () -> state.navDrawerOpen.set(!state.navDrawerOpen.peek()));
        button.testTag("gallery.navToggle");
        return button;
    }

    /// Preferences that invalidate the immutable menu descriptors.
    @NotNullByDefault
    private record MenuChecks(boolean automatic, String family, String backend) {}

    /// Marks the automatic choice independently of the resolved locale.
    private MenuItem languageItem(String label, @Nullable Locale locale, MenuChecks checks) {
        boolean checked = checks.automatic() ? locale == null : state.locale.peek().equals(locale);
        return MenuItem.checkbox(label, "", checked, () -> state.selectLanguage(locale));
    }

    /// Builds the application menus for the current locale and preferences.
    private MenuBarWidget buildMenuBar(StudioMessages m, MenuChecks checks) {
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
                MenuItem.checkbox(m.fontSystemDefault(), "", checks.family().equals("system-ui"),
                        () -> state.selectUIFont("system-ui")),
                MenuItem.separator(),
                MenuItem.checkbox(m.fontSans(), "", checks.family().equals("sans-serif"),
                        () -> state.selectUIFont("sans-serif")),
                MenuItem.checkbox(m.fontSerif(), "", checks.family().equals("serif"),
                        () -> state.selectUIFont("serif")),
                MenuItem.checkbox(m.fontMono(), "", checks.family().equals("monospace"),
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
        return MenuBarWidget.of(List.of(
                new MenuBarMenu(m.menuFile(), fileItems),
                new MenuBarMenu(m.menuView(), viewItems),
                new MenuBarMenu(m.menuRenderer(), renderers.options().apply(checks.backend()).stream().map(option ->
                        MenuItem.checkbox(state.backendLabel(option), "", option.id().equalsIgnoreCase(checks.backend()),
                                () -> selectRenderer(option, () -> {}))).toList()),
                new MenuBarMenu(m.menuHelp(), List.of(
                        MenuItem.of(m.menuShortcuts(), () -> state.page.set(GalleryState.PAGE_DESIGN))))));
    }

    /// Quick actions share the menu bar's density and writing direction.
    private Widget headerControls(@Nullable DevToolsSession tools, StudioMessages m, CommandPaletteWidget launcher,
                                  boolean compact) {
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
        });
        appearance.testTag("gallery.theme");
        var items = new ArrayList<Widget>();
        items.add(TooltipWidget.of(IconButtonWidget.of(StandardIcon.SEARCH, m.cmdPalette(), launcher::open)
                .size(ControlSize.S), m.cmdPalette()).shortcut("Ctrl+K").placement(placement));
        if (state.isChinese()) {
            Supplier<String> writing = () -> m.writingMode() + " · "
                    + (state.verticalRl() ? m.writingVerticalRl() : m.writingHorizontal());
            var toggle = headerButton(() -> state.verticalRl()
                    ? GalleryIcons.Icon.WRITING_VERTICAL : GalleryIcons.Icon.WRITING_HORIZONTAL,
                    writing.get(), () -> state.setChineseVertical(!state.verticalRl())).selected(state.verticalRl());
            items.add(TooltipWidget.of(toggle, writing).placement(placement));
        }
        items.add(AppearanceStudio.build(state, this::followSystem, picker, placement));
        items.add(TooltipWidget.of(appearance, () -> {
            String mode = GalleryState.appearanceLabel(state.effectiveAppearance.get(), m);
            String detail = state.followSystem.get() ? m.followSystem() + " (" + mode + ")" : mode;
            return m.menuTheme() + " · " + detail;
        }).placement(placement));

        if (!compact) {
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
            });
            density.testTag("gallery.density");
            items.add(TooltipWidget.of(density, () -> m.menuDensity() + " · " + densityLabel(state.density.get(), m))
                    .placement(placement));
        }
        if (tools != null) {
            var inspector = headerButton(() -> GalleryIcons.Icon.INSPECTOR, m.inspector(), tools::toggle)
                    .selected(tools.state().open());
            items.add(TooltipWidget.of(inspector, m.inspector()).shortcut("F12").placement(placement));
        }
        return FlexWidget.create(FlexDirection.INLINE).gap(2f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(items.toArray(Widget[]::new));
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
    private static final class HeaderTrailing extends Component {
        /// Toolbar preceding the native caption buttons.
        private final Widget controls;

        /// Wraps the localized header controls.
        HeaderTrailing(Widget controls) { this.controls = controls; }

        /// Places the separator beside right-aligned caption controls.
        @Override protected Widget build(BuildContext cx) {
            if (!cx.environment().get(PlatformEtiquette.KEY).windowControlsOnRight()) return controls;
            var separator = BoxWidget.create().size(1f, 16f);
            separator.style(s -> s.bind(StyleKey.BACKGROUND,
                    () -> Brush.solid(GalleryComponents.m3Tokens(separator.environment()) == null
                            ? Theme.from(separator.environment()).palette().borderSubtle() : Color.TRANSPARENT)));
            return RowWidget.create().gap(4f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(controls, separator);
        }
    }

    /// Uses native caption integration when available and shows a drawer toggle when compact.
    private Widget buildHeader(Widget menus, Widget trailing, StudioMessages m, boolean compact) {
        var brand = RowWidget.create().gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                GalleryIcons.brandEmblem(24f),
                GalleryComponents.text(m.appTitle(), 14f, 700, false).maxLines(1));
        Widget leading;
        if (state.vertical()) {
            leading = compact ? RowWidget.create().gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                    .children(navToggle(m), brand) : brand;
        } else if (compact) {
            leading = RowWidget.create().gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                    .children(navToggle(m), brand);
        } else {
            leading = RowWidget.create().gap(10f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                    BoxWidget.create().style(s -> s.paddingInline(6f)).child(brand),
                    BoxWidget.create().size(1f, 18f).style(s -> s.bind(StyleKey.BACKGROUND,
                            () -> Brush.solid(GalleryComponents.m3Tokens(brand.environment()) == null
                            ? Theme.from(brand.environment()).palette().borderSubtle() : Color.TRANSPARENT))),
                    menus);
        }

        @Nullable var capability = window.queryCapability(TitlebarCapability.class);
        if (capability != null) {
            var utilities = state.vertical() ? trailing : new HeaderTrailing(trailing);
            return TitlebarWidget.of("").bind(capability).leading(leading).trailing(utilities)
                    .onClose(session.platformHost().eventLoop()::requestExit);
        }

        var bar = BoxWidget.create().child(
                RowWidget.create().gap(12f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                        leading, FlexItemWidget.grow(1).applyTo(BoxWidget.create()), trailing));
        bar.style(s -> s.paddingInline(14f).paddingBlock(8f)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(chrome(bar, false))));
        return FlexWidget.create(FlexDirection.BLOCK).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(bar, chromeDivider(false));
    }

    /// Builds the persistent wide sidebar rail with six curated destinations.
    private Widget buildRail(StudioMessages m) {
        var rail = BoxWidget.create();
        rail.width(state.vertical() ? 268f : 220f);
        rail.child(buildRailContent(m, false));
        rail.style(s -> s.paddingInline(12f).paddingBlock(14f)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(chrome(rail, false))));
        return rail;
    }

    /// Builds the grouped navigation items and renderer selector shared by the rail and compact drawer.
    private Widget buildRailContent(StudioMessages m, boolean inDrawer) {
        var navContent = FlexWidget.create(FlexDirection.BLOCK).gap(8f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                navGroup(m.navDiscover(), List.of(
                        new NavSpec(GalleryState.PAGE_OVERVIEW, GalleryIcons.Icon.OVERVIEW, m.navOverview()),
                        new NavSpec(GalleryState.PAGE_DESIGN, GalleryIcons.Icon.CONTROLS, m.navControls()),
                        new NavSpec(GalleryState.PAGE_TYPOGRAPHY, GalleryIcons.Icon.TYPOGRAPHY, m.navTypography())),
                        inDrawer),
                navGroup(m.navWorkspaces(), List.of(
                        new NavSpec(GalleryState.PAGE_DATA, GalleryIcons.Icon.DATA, m.navData()),
                        new NavSpec(GalleryState.PAGE_GRAPHICS, GalleryIcons.Icon.GRAPHICS, m.navGraphics()),
                        new NavSpec(GalleryState.PAGE_PLATFORM, GalleryIcons.Icon.PLATFORM, m.navPlatform())),
                        inDrawer));

        var footer = FlexWidget.create(FlexDirection.BLOCK).gap(8f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                chromeDivider(state.vertical() && !inDrawer),
                GalleryComponents.text(m.menuRenderer(), 10.5f, 700, true).maxLines(1),
                backendControl());

        if (inDrawer) {
            // Drawer already wraps its body in a ScrollView; avoid nesting an unbounded inner ScrollView.
            return FlexWidget.create(FlexDirection.BLOCK).gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                    .children(navContent, footer);
        }
        var navScroll = state.vertical()
                ? ScrollViewWidget.of(navContent).fitHeight(true)
                : ScrollViewWidget.of(navContent).fitWidth(true);
        if (state.vertical()) {
            return RowWidget.create().gap(10f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                    FlexItemWidget.grow(1).applyTo(navScroll),
                    footer);
        }
        return FlexWidget.create(FlexDirection.BLOCK).gap(10f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(FlexItemWidget.grow(1).applyTo(navScroll), footer);
    }

    /// Descriptor for one sidebar navigation destination.
    @NotNullByDefault
    private record NavSpec(int page, GalleryIcons.Icon icon, String label) {}

    /// Builds a grouped sidebar navigation section.
    private Widget navGroup(String caption, List<NavSpec> specs, boolean closeDrawerOnClick) {
        var list = new ArrayList<Widget>(specs.size() + 1);
        list.add(BoxWidget.create().style(s -> s.paddingInline(10f).paddingBlock(6f))
                .child(GalleryComponents.text(caption, 10f, 700, true).maxLines(1)));
        for (var spec : specs) {
            var selected = Signal.computed(() -> state.page.get() == spec.page());
            list.add(new GalleryComponents.NavItem(selected, spec.icon(), spec.label(), () -> {
                state.page.set(spec.page());
                if (closeDrawerOnClick) state.navDrawerOpen.set(false);
                state.statusMessage.set(state.messages().opened(spec.label()));
            }, "gallery.page." + spec.page()));
        }
        return FlexWidget.create(FlexDirection.BLOCK).gap(2f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(list.toArray(Widget[]::new));
    }

    /// Builds the quiet bottom status strip reporting live status, mirroring state, active UI font, and locale.
    private Widget buildStatusBar(StudioMessages m) {
        var left = GalleryComponents.boundText(() -> state.statusMessage.get().isEmpty()
                ? m.ready() : state.statusMessage.get(), 11.5f, 400, true).maxLines(1);

        var rightItems = new ArrayList<Widget>();
        if (state.mirroring) {
            rightItems.add(TextWidget.bind(() -> {
                int v = state.viewers.get();
                int c = state.controllers.get();
                return v + c == 0 ? "" : m.mirror(v, c);
            }).maxLines(1).style(s -> s.fontSize(11.5f).fontWeight(600).foreground(Color.argb8(0xffe04b38))));
        }
        rightItems.add(GalleryComponents.boundText(state::uiFontDisplayLabel, 11.5f, 500, true).maxLines(1));
        rightItems.add(GalleryComponents.text("·", 11.5f, 400, true));
        rightItems.add(GalleryComponents.boundText(() -> {
            var loc = state.locale.get();
            String dir = loc.getScript().equals("Mong") ? "V-LR" : state.messages().isRightToLeft() ? "RTL" : "LTR";
            return loc.toLanguageTag() + " " + dir;
        }, 11.5f, 500, true).maxLines(1));

        var bar = BoxWidget.create().child(
                FlexWidget.create(FlexDirection.INLINE).gap(10f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                        FlexItemWidget.grow(1).applyTo(left),
                        FlexWidget.create(FlexDirection.INLINE).gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                                .children(rightItems.toArray(Widget[]::new))));
        bar.style(s -> s.paddingInline(16f).paddingBlock(6f)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(chrome(bar, false))));
        return bar;
    }

    /// Matches the small menu targets using Gallery's custom vector artwork.
    private static IconButtonWidget headerButton(Supplier<GalleryIcons.Icon> icon, String name, Runnable action) {
        return IconButtonWidget.custom((canvas, bounds, tint, stroke) ->
                GalleryIcons.paint(canvas, icon.get(), bounds, tint, stroke), name, action).size(ControlSize.S);
    }

    /// Provides searchable commands for all six rooms, key sub-tabs, preferences, and window actions.
    private CommandPaletteWidget launcher(StudioMessages m, Runnable reset) {
        var commands = new ArrayList<CommandItem>();
        var rooms = List.of(m.navOverview(), m.navControls(), m.navTypography(),
                m.navData(), m.navGraphics(), m.navPlatform());
        for (int i = 0; i < rooms.size(); i++) {
            int page = i;
            commands.add(CommandItem.of("page-" + page, rooms.get(page), () -> state.page.set(page))
                    .withGroup(m.cmdNavigate()).withIcon(StandardIcon.CHEVRON_RIGHT));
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
        commands.add(CommandItem.of("reset", m.menuResetState(), reset).withGroup(m.cmdTools()));
        return CommandPaletteWidget.of(commands).placeholder(m.cmdSearch()).emptyText(m.cmdEmpty()).footerHint(m.cmdHint());
    }
}
