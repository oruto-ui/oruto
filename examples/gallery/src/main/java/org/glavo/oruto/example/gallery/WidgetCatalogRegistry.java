package org.glavo.oruto.example.gallery;

import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import org.glavo.oruto.base.reactive.ReadableBooleanSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.toast.ToastRequest;
import org.glavo.oruto.theme.Density;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeScope;
import org.glavo.oruto.theme.spectrum2.Spectrum2Appearance;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Declarative catalog registry indexing all standard, Material 3, and Fluent 2 controls for the Widget Catalog room.
@NotNullByDefault
public final class WidgetCatalogRegistry {
    /// Theme pack set covering all four shipped design systems.
    static final @Unmodifiable Set<GalleryState.ThemePack> ALL_PACKS =
            Set.copyOf(EnumSet.allOf(GalleryState.ThemePack.class));
    /// Theme pack set restricted to Material Design 3.
    static final @Unmodifiable Set<GalleryState.ThemePack> ONLY_M3 =
            Set.of(GalleryState.ThemePack.MATERIAL3);
    /// Theme pack set restricted to Microsoft Fluent 2.
    static final @Unmodifiable Set<GalleryState.ThemePack> ONLY_FLUENT2 =
            Set.of(GalleryState.ThemePack.FLUENT2);

    /// Eight ordered categories displayed in the Widget Catalog directory.
    @NotNullByDefault
    enum CatalogCategory {
        /// Buttons, segmented toggles, button matrices, and command bars.
        ACTIONS("actions", StudioMessages::catGroupActions),
        /// Single-line, masked, numeric, search, multiline, and virtual keyboard inputs.
        INPUTS("inputs", StudioMessages::catGroupInputs),
        /// Checkboxes, radios, switches, sliders, calendars, and color pickers.
        SELECTION("selection", StudioMessages::catGroupSelection),
        /// Tabs, breadcrumbs, accordions, split/inspector panes, and navigation stacks.
        NAVIGATION("navigation", StudioMessages::catGroupNavigation),
        /// Badges, tags, avatars, progress indicators, alerts, skeletons, and prompts.
        FEEDBACK("feedback", StudioMessages::catGroupFeedback),
        /// Dialogs, modals, drawers, sheets, popovers, menus, tooltips, and toasts.
        OVERLAYS("overlays", StudioMessages::catGroupOverlays),
        /// Material Design 3 exclusive components.
        MATERIAL3("material3", StudioMessages::catGroupMaterial3),
        /// Microsoft Fluent 2 exclusive components.
        FLUENT2("fluent2", StudioMessages::catGroupFluent2);

        /// Stable identifier used by state signals and navigation.
        private final String id;
        /// Localized category label accessor.
        private final Function<StudioMessages, String> labelFn;

        /// Initializes a catalog category descriptor.
        CatalogCategory(String id, Function<StudioMessages, String> labelFn) {
            this.id = id;
            this.labelFn = labelFn;
        }

        /// Returns the stable lowercase category ID.
        String id() {
            return id;
        }

        /// Returns the localized display label for this category.
        String label(StudioMessages m) {
            return labelFn.apply(m);
        }

        /// Returns the exclusive theme pack required by this category, or {@code null} for universal categories.
        @Nullable GalleryState.ThemePack exclusivePack() {
            return switch (this) {
                case MATERIAL3 -> GalleryState.ThemePack.MATERIAL3;
                case FLUENT2 -> GalleryState.ThemePack.FLUENT2;
                default -> null;
            };
        }

        /// Resolves a category by stable ID, defaulting to {@link #ACTIONS}.
        static CatalogCategory fromId(String id) {
            for (var c : values()) {
                if (c.id.equals(id)) return c;
            }
            return ACTIONS;
        }
    }

    /// Shared reactive toggles and overlay hooks passed to every preview builder.
    @NotNullByDefault
    record CatalogPreviewContext(
            ReadableBooleanSignal disabled,
            ReadableBooleanSignal animate,
            Consumer<String> onEvent,
            Consumer<WidgetSpec> openStageOverlay,
            Runnable closeStageOverlay,
            Consumer<ToastRequest> showToast,
            DemoFonts fonts) {}

    /// Metadata and lazy card/detail preview builders for a single catalog control.
    @NotNullByDefault
    record CatalogEntry(
            String id,
            CatalogCategory category,
            String apiName,
            Function<StudioMessages, String> title,
            Function<StudioMessages, String> summary,
            @Unmodifiable List<String> keywords,
            @Unmodifiable Set<GalleryState.ThemePack> supportedPacks,
            BiFunction<CatalogPreviewContext, StudioMessages, WidgetSpec> cardPreview,
            BiFunction<CatalogPreviewContext, StudioMessages, WidgetSpec> detailPreview) {

        /// Checks case-insensitive search match against ID, API name, title, summary, category, and keywords.
        boolean matches(String query, StudioMessages m) {
            String trimmed = query.trim().toLowerCase(Locale.ROOT);
            if (trimmed.isEmpty()) return true;
            if (id.toLowerCase(Locale.ROOT).contains(trimmed)
                    || apiName.toLowerCase(Locale.ROOT).contains(trimmed)
                    || title.apply(m).toLowerCase(Locale.ROOT).contains(trimmed)
                    || summary.apply(m).toLowerCase(Locale.ROOT).contains(trimmed)
                    || category.id().contains(trimmed)
                    || category.label(m).toLowerCase(Locale.ROOT).contains(trimmed)) {
                return true;
            }
            for (var kw : keywords) {
                if (kw.toLowerCase(Locale.ROOT).contains(trimmed)) return true;
            }
            return false;
        }

        /// Returns the sole required theme pack when exclusive, or {@code null} when supported everywhere.
        @Nullable GalleryState.ThemePack exclusivePack() {
            return supportedPacks.size() == 1 ? supportedPacks.iterator().next() : null;
        }
    }

    /// Immutable ordered list of all 111 catalog entries.
    private static final @Unmodifiable List<CatalogEntry> ENTRIES = buildEntries();

    /// Utility container only.
    private WidgetCatalogRegistry() {}

    /// Returns all registered catalog entries in stable display order.
    static @Unmodifiable List<CatalogEntry> entries() {
        return ENTRIES;
    }

    /// Returns all entries belonging to {@code category}.
    static @Unmodifiable List<CatalogEntry> byCategory(CatalogCategory category) {
        return ENTRIES.stream().filter(e -> e.category() == category).toList();
    }

    /// Returns all entries matching {@code query} across all categories.
    static @Unmodifiable List<CatalogEntry> search(String query, StudioMessages m) {
        if (query.isBlank()) return ENTRIES;
        return ENTRIES.stream().filter(e -> e.matches(query, m)).toList();
    }

    /// Looks up a single entry by its stable ID, or returns {@code null} when unknown.
    static @Nullable CatalogEntry findById(@Nullable String id) {
        if (id == null) return null;
        for (var e : ENTRIES) {
            if (e.id().equals(id)) return e;
        }
        return null;
    }

    /// Read-only render matrix entry pairing a catalog preview spec with its enclosing theme.
    @NotNullByDefault
    public record MatrixCase(String id, String packName, String appearance, boolean detail,
                             Theme theme, Supplier<WidgetSpec> spec) {}

    /// Returns the total number of registered catalog controls.
    public static int entryCount() {
        return ENTRIES.size();
    }

    /// Returns matching catalog entry IDs for {@code query} using English labels.
    public static @Unmodifiable List<String> searchIds(String query) {
        var m = StudioMessages.forLocale(Locale.ENGLISH);
        return search(query, m).stream().map(CatalogEntry::id).toList();
    }

    /// Builds card and detail render matrix cases across every entry's supported themes in Light and Dark.
    public static @Unmodifiable List<MatrixCase> matrixCases(DemoFonts fonts) {
        var state = new GalleryState();
        var m = StudioMessages.forLocale(Locale.ENGLISH);
        var disabled = Signal.ofBoolean(false);
        var animate = Signal.ofBoolean(false);
        var ctx = new CatalogPreviewContext(disabled, animate, _ -> {}, _ -> {}, () -> {}, _ -> {}, fonts);
        var cases = new java.util.ArrayList<MatrixCase>(ENTRIES.size() * 8);
        for (var entry : ENTRIES) {
            for (var pack : entry.supportedPacks()) {
                for (var app : new Spectrum2Appearance[]{Spectrum2Appearance.LIGHT, Spectrum2Appearance.DARK}) {
                    var theme = state.buildTheme(pack, app, Density.COMFORTABLE, false);
                    cases.add(new MatrixCase(entry.id(), pack.name(), app.name(), false, theme,
                            () -> ThemeScope.of(theme, entry.cardPreview().apply(ctx, m))));
                    cases.add(new MatrixCase(entry.id(), pack.name(), app.name(), true, theme,
                            () -> ThemeScope.of(theme, entry.detailPreview().apply(ctx, m))));
                }
            }
        }
        return List.copyOf(cases);
    }

    /// Convenience factory creating a catalog entry with fixed English title/summary strings.
    private static CatalogEntry entry(
            String id, CatalogCategory category, String apiName, String title, String summary,
            List<String> keywords, Set<GalleryState.ThemePack> packs,
            BiFunction<CatalogPreviewContext, StudioMessages, WidgetSpec> card,
            BiFunction<CatalogPreviewContext, StudioMessages, WidgetSpec> detail) {
        return new CatalogEntry(id, category, apiName, m -> title, m -> summary,
                List.copyOf(keywords), Set.copyOf(packs),
                Objects.requireNonNull(card, "card"), Objects.requireNonNull(detail, "detail"));
    }

    /// Builds the full 111-entry catalog matrix.
    private static @Unmodifiable List<CatalogEntry> buildEntries() {
        return List.of(
                // --- ACTIONS (10) ---
                entry("action-button", CatalogCategory.ACTIONS, "ActionButton", "Action Button",
                        "Primary, accent, outline, quiet, and destructive push buttons across sizes.",
                        List.of("button", "cta", "variant", "size", "click"), ALL_PACKS,
                        CatalogActionPreviews::actionButtonCard, CatalogActionPreviews::actionButtonDetail),
                entry("icon-button", CatalogCategory.ACTIONS, "IconButton", "Icon Button",
                        "Compact circular and rounded vector icon actions with toggle and badge states.",
                        List.of("icon", "circle", "rounded", "toggle", "badge"), ALL_PACKS,
                        CatalogActionPreviews::iconButtonCard, CatalogActionPreviews::iconButtonDetail),
                entry("toggle-button", CatalogCategory.ACTIONS, "ToggleButton", "Toggle Button",
                        "Checkable action button supporting boolean, tri-state, and themed toggle styles.",
                        List.of("toggle", "checkable", "pressed", "button"), ALL_PACKS,
                        CatalogActionPreviews::toggleButtonCard, CatalogActionPreviews::toggleButtonDetail),
                entry("hyperlink-button", CatalogCategory.ACTIONS, "HyperlinkButton", "Hyperlink Button",
                        "Accessible inline hyperlink button supporting URI launch and visited states.",
                        List.of("link", "hyperlink", "url", "visited", "button"), ALL_PACKS,
                        CatalogActionPreviews::hyperlinkButtonCard, CatalogActionPreviews::hyperlinkButtonDetail),
                entry("split-button", CatalogCategory.ACTIONS, "SplitButton", "Split Button",
                        "Primary action paired with a trailing dropdown menu trigger.",
                        List.of("split", "dropdown", "menu", "button"), ALL_PACKS,
                        CatalogActionPreviews::splitButtonCard, CatalogActionPreviews::splitButtonDetail),
                entry("segmented-control", CatalogCategory.ACTIONS, "SegmentedControl", "Segmented Control",
                        "Mutually exclusive pill selector supporting Auto, Equal, and Proportional sizing.",
                        List.of("segment", "toggle", "group", "sizing"), ALL_PACKS,
                        CatalogActionPreviews::segmentedControlCard, CatalogActionPreviews::segmentedControlDetail),
                entry("button-matrix", CatalogCategory.ACTIONS, "ButtonMatrix", "Button Matrix",
                        "2D tactile keypad and toolbar grid supporting connected hairlines and multi-select.",
                        List.of("matrix", "keypad", "grid", "connected", "separated"), ALL_PACKS,
                        CatalogActionPreviews::buttonMatrixCard, CatalogActionPreviews::buttonMatrixDetail),
                entry("button-bar", CatalogCategory.ACTIONS, "ButtonBar", "Button Bar",
                        "Platform-etiquette ordered action bar for Primary, Cancel, Apply, and Destructive roles.",
                        List.of("action", "role", "etiquette", "cancel", "destructive"), ALL_PACKS,
                        CatalogActionPreviews::buttonBarCard, CatalogActionPreviews::buttonBarDetail),
                entry("command-bar", CatalogCategory.ACTIONS, "CommandBar", "Command Bar",
                        "Responsive priority-overflow toolbar collapsing secondary items into an overflow menu.",
                        List.of("toolbar", "overflow", "commands", "compact"), ALL_PACKS,
                        CatalogActionPreviews::commandBarCard, CatalogActionPreviews::commandBarDetail),
                entry("command-bar-flyout", CatalogCategory.ACTIONS, "CommandBarFlyout", "Command Bar Flyout",
                        "Compact floating mini-toolbar paired with expandable secondary menu commands.",
                        List.of("flyout", "toolbar", "floating", "selection"), ALL_PACKS,
                        CatalogActionPreviews::commandBarFlyoutCard, CatalogActionPreviews::commandBarFlyoutDetail),

                // --- INPUTS (9) ---
                entry("text-field", CatalogCategory.INPUTS, "TextField", "Text Field",
                        "Single-line text input with icons, clear button, validation state, and sizes.",
                        List.of("input", "text", "form", "clearable", "validation"), ALL_PACKS,
                        CatalogInputPreviews::textFieldCard, CatalogInputPreviews::textFieldDetail),
                entry("password-field", CatalogCategory.INPUTS, "PasswordField", "Password Field",
                        "Masked secret input with built-in reveal toggle and invalid state feedback.",
                        List.of("password", "secret", "mask", "input"), ALL_PACKS,
                        CatalogInputPreviews::passwordFieldCard, CatalogInputPreviews::passwordFieldDetail),
                entry("number-field", CatalogCategory.INPUTS, "NumberField", "Number Field",
                        "Numeric stepper supporting suffixes, adaptive stepping, and safe arithmetic expressions.",
                        List.of("number", "stepper", "math", "expression", "spin"), ALL_PACKS,
                        CatalogInputPreviews::numberFieldCard, CatalogInputPreviews::numberFieldDetail),
                entry("search-field", CatalogCategory.INPUTS, "SearchField", "Search Field",
                        "Search input with instant clear action and submit notification.",
                        List.of("search", "filter", "query", "input"), ALL_PACKS,
                        CatalogInputPreviews::searchFieldCard, CatalogInputPreviews::searchFieldDetail),
                entry("text-area", CatalogCategory.INPUTS, "TextArea", "Text Area",
                        "Multi-line editable text box with line count, character counter, and keymap presets.",
                        List.of("multiline", "editor", "textarea", "wrap"), ALL_PACKS,
                        CatalogInputPreviews::textAreaCard, CatalogInputPreviews::textAreaDetail),
                entry("autocomplete", CatalogCategory.INPUTS, "Autocomplete", "Autocomplete",
                        "Filterable dropdown suggestion input supporting grouped options.",
                        List.of("autocomplete", "suggestions", "typeahead", "combo"), ALL_PACKS,
                        CatalogInputPreviews::autocompleteCard, CatalogInputPreviews::autocompleteDetail),
                entry("combo-box", CatalogCategory.INPUTS, "ComboBox", "Combo Box",
                        "Single-select dropdown trigger across compact, medium, and large sizes.",
                        List.of("dropdown", "select", "picker", "menu"), ALL_PACKS,
                        CatalogInputPreviews::comboBoxCard, CatalogInputPreviews::comboBoxDetail),
                entry("form-field", CatalogCategory.INPUTS, "FormField", "Form Field",
                        "Structured wrapper pairing label, required indicator, helper copy, and error text.",
                        List.of("form", "label", "error", "helper", "validation"), ALL_PACKS,
                        CatalogInputPreviews::formFieldCard, CatalogInputPreviews::formFieldDetail),
                entry("osk-keyboard", CatalogCategory.INPUTS, "OSKKeyboard", "On-Screen Keyboard",
                        "Non-focus-stealing embedded QWERTY and numeric virtual keyboard bound to a TextField.",
                        List.of("osk", "keyboard", "virtual", "touch", "qwerty"), ALL_PACKS,
                        CatalogInputPreviews::oskKeyboardCard, CatalogInputPreviews::oskKeyboardDetail),
                entry("tag-input", CatalogCategory.INPUTS, "TagInput", "Tag Input",
                        "Free-form removable pill entry supporting delimiters, paste splitting, validation, and suggestions.",
                        List.of("tag", "chip", "token", "input", "freeform"), ALL_PACKS,
                        CatalogInputPreviews::tagInputCard, CatalogInputPreviews::tagInputDetail),
                entry("pin-input", CatalogCategory.INPUTS, "PinInput", "PIN / OTP Input",
                        "Single-focusable N-cell verification code input with auto-advance, paste, grouping, and masking.",
                        List.of("pin", "otp", "code", "verification", "digits"), ALL_PACKS,
                        CatalogInputPreviews::pinInputCard, CatalogInputPreviews::pinInputDetail),

                // --- SELECTION (10) ---
                entry("checkbox", CatalogCategory.SELECTION, "Checkbox", "Checkbox",
                        "Tri-state selection box supporting Unchecked, Checked, Indeterminate, and Disabled.",
                        List.of("check", "indeterminate", "boolean", "toggle"), ALL_PACKS,
                        CatalogSelectionPreviews::checkboxCard, CatalogSelectionPreviews::checkboxDetail),
                entry("radio-group", CatalogCategory.SELECTION, "RadioGroup", "Radio Group",
                        "Single-choice option group supporting vertical and inline arrangements.",
                        List.of("radio", "choice", "option", "group"), ALL_PACKS,
                        CatalogSelectionPreviews::radioGroupCard, CatalogSelectionPreviews::radioGroupDetail),
                entry("toggle-switch", CatalogCategory.SELECTION, "ToggleSwitch", "Toggle Switch",
                        "Binary on/off switch showcasing theme-native thumb morphing and sizing.",
                        List.of("switch", "toggle", "on", "off", "boolean"), ALL_PACKS,
                        CatalogSelectionPreviews::toggleSwitchCard, CatalogSelectionPreviews::toggleSwitchDetail),
                entry("slider", CatalogCategory.SELECTION, "Slider", "Slider",
                        "Continuous and stepped value slider with optional ticks and value bubble.",
                        List.of("slider", "range", "value", "step", "ticks"), ALL_PACKS,
                        CatalogSelectionPreviews::sliderCard, CatalogSelectionPreviews::sliderDetail),
                entry("range-slider", CatalogCategory.SELECTION, "RangeSlider", "Range Slider",
                        "Dual-thumb interval selector returning synchronized lower and upper bounds.",
                        List.of("range", "interval", "dual", "slider", "bounds"), ALL_PACKS,
                        CatalogSelectionPreviews::rangeSliderCard, CatalogSelectionPreviews::rangeSliderDetail),
                entry("arc-slider", CatalogCategory.SELECTION, "ArcSlider", "Arc Slider",
                        "Polar ring slider with wrap-jump clamping, centered EQ fill, and annular hit testing.",
                        List.of("arc", "slider", "polar", "ring", "hmi", "gauge", "eq"), ALL_PACKS,
                        CatalogPrecisionPreviews::arcSliderCard, CatalogPrecisionPreviews::arcSliderDetail),
                entry("rotary-knob", CatalogCategory.SELECTION, "ArcSlider.knob", "Rotary Knob",
                        "Compact audio/instrument rotary dial with vertical-linear drag, Shift fine-tuning, and reset.",
                        List.of("knob", "rotary", "dial", "daw", "audio", "hmi"), ALL_PACKS,
                        CatalogPrecisionPreviews::rotaryKnobCard, CatalogPrecisionPreviews::rotaryKnobDetail),
                entry("calendar", CatalogCategory.SELECTION, "Calendar", "Calendar",
                        "Inline month calendar supporting single-date and date-range selection.",
                        List.of("calendar", "date", "month", "range"), ALL_PACKS,
                        CatalogSelectionPreviews::calendarCard, CatalogSelectionPreviews::calendarDetail),
                entry("date-picker", CatalogCategory.SELECTION, "DatePicker", "Date Picker",
                        "Compact date input trigger opening a themed calendar popover.",
                        List.of("date", "picker", "calendar", "popover"), ALL_PACKS,
                        CatalogSelectionPreviews::datePickerCard, CatalogSelectionPreviews::datePickerDetail),
                entry("time-picker", CatalogCategory.SELECTION, "TimePicker", "Time Picker",
                        "12h/24h desktop column time picker with wheel, drag-snap, and inline modes.",
                        List.of("time", "picker", "clock", "hour", "minute"), ALL_PACKS,
                        CatalogSelectionPreviews::timePickerCard, CatalogSelectionPreviews::timePickerDetail),
                entry("rating", CatalogCategory.SELECTION, "Rating", "Rating",
                        "Star-rating control supporting half stars, hover preview, placeholders, and RTL.",
                        List.of("rating", "stars", "review", "score"), ALL_PACKS,
                        CatalogSelectionPreviews::ratingCard, CatalogSelectionPreviews::ratingDetail),
                entry("color-picker", CatalogCategory.SELECTION, "ColorPicker", "Color Picker",
                        "Swatch trigger and full interactive sRGB/OKLCH color picker panel with presets.",
                        List.of("color", "oklch", "swatch", "alpha", "palette"), ALL_PACKS,
                        CatalogSelectionPreviews::colorPickerCard, CatalogSelectionPreviews::colorPickerDetail),
                entry("curve-editor", CatalogCategory.SELECTION, "CurveEditor", "Curve Editor",
                        "Visual cubic-bezier easing and multi-keyframe piecewise curve editor with live preview.",
                        List.of("curve", "easing", "bezier", "keyframe", "animation", "tangent"), ALL_PACKS,
                        CatalogCreativePreviews::curveEditorCard, CatalogCreativePreviews::curveEditorDetail),
                entry("gradient-editor", CatalogCategory.SELECTION, "GradientEditor", "Gradient Editor",
                        "Multi-stop gradient bar with alpha checkerboard, tear-off pins, and OKLab/sRGB switching.",
                        List.of("gradient", "stop", "oklab", "srgb", "alpha", "color"), ALL_PACKS,
                        CatalogCreativePreviews::gradientEditorCard, CatalogCreativePreviews::gradientEditorDetail),

                // --- NAVIGATION (11) ---
                entry("tabs", CatalogCategory.NAVIGATION, "Tabs", "Tabs",
                        "Tab strip with spring indicator, icons, closable tabs, and switched content pane.",
                        List.of("tabs", "tabbar", "switch", "closable"), ALL_PACKS,
                        CatalogNavigationPreviews::tabsCard, CatalogNavigationPreviews::tabsDetail),
                entry("breadcrumb", CatalogCategory.NAVIGATION, "Breadcrumb", "Breadcrumb",
                        "Hierarchical clickable path trail with automatic overflow truncation.",
                        List.of("breadcrumb", "path", "trail", "navigation"), ALL_PACKS,
                        CatalogNavigationPreviews::breadcrumbCard, CatalogNavigationPreviews::breadcrumbDetail),
                entry("accordion", CatalogCategory.NAVIGATION, "Accordion", "Accordion",
                        "Collapsible section stack supporting single or multiple expanded panels.",
                        List.of("accordion", "collapse", "expand", "section"), ALL_PACKS,
                        CatalogNavigationPreviews::accordionCard, CatalogNavigationPreviews::accordionDetail),
                entry("disclosure", CatalogCategory.NAVIGATION, "Disclosure", "Disclosure",
                        "Lightweight expandable summary and details toggle with optional trailing accessory.",
                        List.of("disclosure", "details", "summary", "toggle"), ALL_PACKS,
                        CatalogNavigationPreviews::disclosureCard, CatalogNavigationPreviews::disclosureDetail),
                entry("divider", CatalogCategory.NAVIGATION, "Divider", "Divider",
                        "Horizontal, vertical, inset, and labeled hairline separator.",
                        List.of("divider", "separator", "rule", "line"), ALL_PACKS,
                        CatalogNavigationPreviews::dividerCard, CatalogNavigationPreviews::dividerDetail),
                entry("split-pane", CatalogCategory.NAVIGATION, "SplitPane", "Split Pane",
                        "Draggable horizontal and vertical pane splitters with minimum extent guards.",
                        List.of("split", "pane", "divider", "resize", "splitter"), ALL_PACKS,
                        CatalogNavigationPreviews::splitPaneCard, CatalogNavigationPreviews::splitPaneDetail),
                entry("list-detail-pane", CatalogCategory.NAVIGATION, "ListDetailPane", "List Detail Pane",
                        "Adaptive master-detail layout pairing a selectable list with a contextual detail view.",
                        List.of("master", "detail", "list", "pane", "adaptive"), ALL_PACKS,
                        CatalogNavigationPreviews::listDetailPaneCard, CatalogNavigationPreviews::listDetailPaneDetail),
                entry("inspector-pane", CatalogCategory.NAVIGATION, "InspectorPane", "Inspector Pane",
                        "Collapsible trailing property inspector pane supporting compact sheet fallback.",
                        List.of("inspector", "sidebar", "panel", "drawer"), ALL_PACKS,
                        CatalogNavigationPreviews::inspectorPaneCard, CatalogNavigationPreviews::inspectorPaneDetail),
                entry("navigation-stack", CatalogCategory.NAVIGATION, "NavigationStack", "Navigation Stack",
                        "Type-safe push/pop/popToRoot route stack with RTL-aware transitions.",
                        List.of("navigation", "stack", "route", "push", "pop"), ALL_PACKS,
                        CatalogNavigationPreviews::navigationStackCard, CatalogNavigationPreviews::navigationStackDetail),
                entry("pips-pager", CatalogCategory.NAVIGATION, "PipsPager", "Pips Pager",
                        "Compact dot page indicator with shrinking overflow window and arrow stepping.",
                        List.of("pips", "pager", "dots", "pages", "indicator"), ALL_PACKS,
                        CatalogNavigationPreviews::pipsPagerCard, CatalogNavigationPreviews::pipsPagerDetail),
                entry("flip-view", CatalogCategory.NAVIGATION, "FlipView", "Flip View",
                        "Lightweight snapped page viewer with drag threshold, chevrons, and integrated pager.",
                        List.of("flip", "pager", "carousel", "slides", "swipe"), ALL_PACKS,
                        CatalogNavigationPreviews::flipViewCard, CatalogNavigationPreviews::flipViewDetail),
                entry("carousel", CatalogCategory.NAVIGATION, "Carousel", "Carousel",
                        "Theme-neutral multi-item keyline-masked carousel supporting virtualized browsing and snap springs.",
                        List.of("carousel", "keyline", "slides", "scroll", "gallery"), ALL_PACKS,
                        CatalogNavigationPreviews::carouselCard, CatalogNavigationPreviews::carouselDetail),
                entry("aspect-ratio", CatalogCategory.NAVIGATION, "AspectRatio", "Aspect Ratio",
                        "Single-child layout container constraining width and height to a target ratio.",
                        List.of("aspect", "ratio", "layout", "16:9"), ALL_PACKS,
                        CatalogNavigationPreviews::aspectRatioCard, CatalogNavigationPreviews::aspectRatioDetail),
                entry("fractionally-sized-box", CatalogCategory.NAVIGATION, "FractionallySizedBox", "Fractionally Sized Box",
                        "Layout container sizing its child to fractions of the incoming maximum constraints.",
                        List.of("fraction", "percent", "layout", "width"), ALL_PACKS,
                        CatalogNavigationPreviews::fractionallySizedBoxCard, CatalogNavigationPreviews::fractionallySizedBoxDetail),
                entry("indexed-stack", CatalogCategory.NAVIGATION, "IndexedStack", "Indexed Stack",
                        "Displays one active child while hibernating inactive siblings to preserve state.",
                        List.of("stack", "indexed", "activity", "hibernate"), ALL_PACKS,
                        CatalogNavigationPreviews::indexedStackCard, CatalogNavigationPreviews::indexedStackDetail),
                entry("wrap-overflow", CatalogCategory.NAVIGATION, "Wrap", "Wrap Overflow",
                        "Multi-run wrapping layout with maxLines clamping and reactive +N overflow summary.",
                        List.of("wrap", "overflow", "maxlines", "flow"), ALL_PACKS,
                        CatalogNavigationPreviews::wrapOverflowCard, CatalogNavigationPreviews::wrapOverflowDetail),
                entry("clip-path", CatalogCategory.NAVIGATION, "ClipPath", "Clip Path",
                        "Exact arbitrary vector path clipping matching both rendering and hit testing.",
                        List.of("clip", "path", "polygon", "star", "circle"), ALL_PACKS,
                        CatalogNavigationPreviews::clipPathCard, CatalogNavigationPreviews::clipPathDetail),
                entry("card", CatalogCategory.NAVIGATION, "Card", "Card",
                        "Neutral elevated, filled, and outlined surface container adapting across themes.",
                        List.of("card", "elevated", "filled", "outlined", "surface"), ALL_PACKS,
                        CatalogNavigationPreviews::cardCard, CatalogNavigationPreviews::cardDetail),
                entry("list-item", CatalogCategory.NAVIGATION, "ListItem", "List Item",
                        "Structured row supporting overlines, icons, badges, checkable, and switchable modes.",
                        List.of("list", "item", "row", "settings", "checkable"), ALL_PACKS,
                        CatalogNavigationPreviews::listItemCard, CatalogNavigationPreviews::listItemDetail),
                entry("interactive-viewer", CatalogCategory.NAVIGATION, "InteractiveViewer", "Interactive Viewer",
                        "Pannable and cursor-anchored zoomable viewport with inertia and keyboard controls.",
                        List.of("pan", "zoom", "viewer", "canvas", "pinch"), ALL_PACKS,
                        CatalogNavigationPreviews::interactiveViewerCard, CatalogNavigationPreviews::interactiveViewerDetail),
                entry("reorderable-list", CatalogCategory.NAVIGATION, "ReorderableList", "Reorderable List",
                        "Keyed drag-and-drop list with live midpoint displacement, auto-scroll, and Alt+Arrow reorder.",
                        List.of("reorder", "drag", "drop", "list", "sort"), ALL_PACKS,
                        CatalogNavigationPreviews::reorderableListCard, CatalogNavigationPreviews::reorderableListDetail),
                entry("stepper", CatalogCategory.NAVIGATION, "Stepper", "Stepper",
                        "Horizontal and vertical multi-step wizard with state badges, connectors, and animated bodies.",
                        List.of("stepper", "wizard", "steps", "workflow"), ALL_PACKS,
                        CatalogNavigationPreviews::stepperCard, CatalogNavigationPreviews::stepperDetail),
                entry("pagination", CatalogCategory.NAVIGATION, "Pagination", "Pagination",
                        "1-based page bar with smart ellipsis collapsing, First/Last jumps, compact mode, and page size.",
                        List.of("pagination", "pages", "pager", "table", "ellipsis"), ALL_PACKS,
                        CatalogNavigationPreviews::paginationCard, CatalogNavigationPreviews::paginationDetail),

                // --- FEEDBACK (11) ---
                entry("badge", CatalogCategory.FEEDBACK, "Badge", "Badge",
                        "Semantic Tone × BadgeVariant pills alongside numeric count and dot indicators.",
                        List.of("badge", "pill", "count", "dot", "status"), ALL_PACKS,
                        CatalogFeedbackPreviews::badgeCard, CatalogFeedbackPreviews::badgeDetail),
                entry("tag-group", CatalogCategory.FEEDBACK, "Tag / TagGroup", "Tag Group",
                        "Selectable and removable filter chips arranged in a wrapping group.",
                        List.of("tag", "chip", "filter", "removable", "group"), ALL_PACKS,
                        CatalogFeedbackPreviews::tagGroupCard, CatalogFeedbackPreviews::tagGroupDetail),
                entry("avatar", CatalogCategory.FEEDBACK, "Avatar / AvatarGroup", "Avatar & Group",
                        "Circular and rounded-square user avatars with presence status dots and overlap stacks.",
                        List.of("avatar", "user", "presence", "group", "initials"), ALL_PACKS,
                        CatalogFeedbackPreviews::avatarCard, CatalogFeedbackPreviews::avatarDetail),
                entry("progress-bar", CatalogCategory.FEEDBACK, "ProgressBar", "Progress Bar",
                        "Determinate slider-linked progress track and indeterminate sweep indicator.",
                        List.of("progress", "bar", "loading", "indeterminate"), ALL_PACKS,
                        CatalogFeedbackPreviews::progressBarCard, CatalogFeedbackPreviews::progressBarDetail),
                entry("spinner", CatalogCategory.FEEDBACK, "Spinner", "Spinner",
                        "Circular indeterminate activity indicator gated cleanly on Animate toggle.",
                        List.of("spinner", "loading", "activity", "busy"), ALL_PACKS,
                        CatalogFeedbackPreviews::spinnerCard, CatalogFeedbackPreviews::spinnerDetail),
                entry("inline-alert", CatalogCategory.FEEDBACK, "InlineAlert", "Inline Alert",
                        "Neutral, Accent, Informative, Positive, Warning, and Negative contextual banners.",
                        List.of("alert", "banner", "notice", "warning", "error"), ALL_PACKS,
                        CatalogFeedbackPreviews::inlineAlertCard, CatalogFeedbackPreviews::inlineAlertDetail),
                entry("skeleton", CatalogCategory.FEEDBACK, "Skeleton", "Skeleton",
                        "Text, circle, and rectangle loading placeholders with opt-in shimmer.",
                        List.of("skeleton", "shimmer", "placeholder", "loading"), ALL_PACKS,
                        CatalogFeedbackPreviews::skeletonCard, CatalogFeedbackPreviews::skeletonDetail),
                entry("empty-state", CatalogCategory.FEEDBACK, "EmptyState", "Empty State",
                        "Centered zero-data view with icon, heading, description, and primary action.",
                        List.of("empty", "zero", "placeholder", "cta"), ALL_PACKS,
                        CatalogFeedbackPreviews::emptyStateCard, CatalogFeedbackPreviews::emptyStateDetail),
                entry("numeric-text", CatalogCategory.FEEDBACK, "NumericText", "Numeric Text",
                        "Rolling tabular-figure counter animating digit diffs on step changes.",
                        List.of("numeric", "counter", "digits", "roll", "tnum"), ALL_PACKS,
                        CatalogFeedbackPreviews::numericTextCard, CatalogFeedbackPreviews::numericTextDetail),
                entry("gamepad-prompt-bar", CatalogCategory.FEEDBACK, "GamepadPromptBar", "Gamepad Prompt Bar",
                        "Vector controller glyphs across Xbox, PlayStation, Switch, and contextual prompt bar.",
                        List.of("gamepad", "controller", "glyph", "xbox", "playstation", "nintendo"), ALL_PACKS,
                        CatalogFeedbackPreviews::gamepadPromptBarCard, CatalogFeedbackPreviews::gamepadPromptBarDetail),
                entry("info-label", CatalogCategory.FEEDBACK, "InfoLabel", "Info Label",
                        "Concise label paired with a trailing info button opening tooltip or popover help.",
                        List.of("info", "label", "help", "tooltip", "popover"), ALL_PACKS,
                        CatalogFeedbackPreviews::infoLabelCard, CatalogFeedbackPreviews::infoLabelDetail),
                entry("progress-ring", CatalogCategory.FEEDBACK, "ProgressRing", "Progress Ring",
                        "Determinate and indeterminate circular progress arc with optional center percentage.",
                        List.of("progress", "ring", "circular", "loading"), ALL_PACKS,
                        CatalogFeedbackPreviews::progressRingCard, CatalogFeedbackPreviews::progressRingDetail),
                entry("scale", CatalogCategory.FEEDBACK, "Scale", "Scale",
                        "Linear and circular instrument scale with cached ticks, alert sections, and live indicators.",
                        List.of("scale", "ruler", "gauge", "ticks", "hmi", "meter"), ALL_PACKS,
                        CatalogPrecisionPreviews::scaleCard, CatalogPrecisionPreviews::scaleDetail),
                entry("badged-box", CatalogCategory.FEEDBACK, "BadgedBox", "Badged Box",
                        "Anchored corner badge overlay for icon buttons, avatars, and action triggers.",
                        List.of("badge", "box", "overlay", "dot", "count"), ALL_PACKS,
                        CatalogFeedbackPreviews::badgedBoxCard, CatalogFeedbackPreviews::badgedBoxDetail),
                entry("swipe-to-dismiss", CatalogCategory.FEEDBACK, "SwipeToDismiss", "Swipe to Dismiss",
                        "Horizontal swipe container with reveal backgrounds, veto guard, and height collapse.",
                        List.of("swipe", "dismiss", "archive", "delete", "gesture"), ALL_PACKS,
                        CatalogFeedbackPreviews::swipeToDismissCard, CatalogFeedbackPreviews::swipeToDismissDetail),

                // --- OVERLAYS (11) ---
                entry("dialog", CatalogCategory.OVERLAYS, "Dialog", "Dialog",
                        "Confirmation dialog mounted directly inside the active local ThemeScope overlay stack.",
                        List.of("dialog", "confirm", "modal", "destructive"), ALL_PACKS,
                        CatalogOverlayPreviews::dialogCard, CatalogOverlayPreviews::dialogDetail),
                entry("typed-dialog", CatalogCategory.OVERLAYS, "TypedDialog", "Typed Dialog",
                        "Three-way Save / Don't Save / Cancel dialog resolving a typed result.",
                        List.of("typed", "dialog", "save", "result", "async"), ALL_PACKS,
                        CatalogOverlayPreviews::typedDialogCard, CatalogOverlayPreviews::typedDialogDetail),
                entry("modal", CatalogCategory.OVERLAYS, "Modal", "Modal",
                        "Framed and unframed custom modal window with scrim and Escape dismissal.",
                        List.of("modal", "scrim", "window", "overlay"), ALL_PACKS,
                        CatalogOverlayPreviews::modalCard, CatalogOverlayPreviews::modalDetail),
                entry("drawer", CatalogCategory.OVERLAYS, "Drawer", "Drawer",
                        "Edge-anchored start and end drawers inheriting the local preview theme.",
                        List.of("drawer", "panel", "side", "overlay"), ALL_PACKS,
                        CatalogOverlayPreviews::drawerCard, CatalogOverlayPreviews::drawerDetail),
                entry("sheet", CatalogCategory.OVERLAYS, "Sheet", "Sheet",
                        "Multi-detent bottom sheet supporting drag handle and spring detent transitions.",
                        List.of("sheet", "bottom", "detent", "presentation"), ALL_PACKS,
                        CatalogOverlayPreviews::sheetCard, CatalogOverlayPreviews::sheetDetail),
                entry("popover", CatalogCategory.OVERLAYS, "Popover", "Popover",
                        "Anchored floating popover hosting interactive controls in the local theme.",
                        List.of("popover", "anchored", "floating", "popup"), ALL_PACKS,
                        CatalogOverlayPreviews::popoverCard, CatalogOverlayPreviews::popoverDetail),
                entry("context-menu", CatalogCategory.OVERLAYS, "ContextMenu", "Context Menu",
                        "Right-click context menu supporting submenus, check items, and destructive actions.",
                        List.of("context", "menu", "right-click", "submenu"), ALL_PACKS,
                        CatalogOverlayPreviews::contextMenuCard, CatalogOverlayPreviews::contextMenuDetail),
                entry("menu", CatalogCategory.OVERLAYS, "Menu", "Menu",
                        "Standalone dropdown menu with checkable items, separators, and roles.",
                        List.of("menu", "dropdown", "items", "action"), ALL_PACKS,
                        CatalogOverlayPreviews::menuCard, CatalogOverlayPreviews::menuDetail),
                entry("tooltip", CatalogCategory.OVERLAYS, "Tooltip", "Tooltip",
                        "Hover and focus tooltip supporting Top, Bottom, Start, End placements and shortcuts.",
                        List.of("tooltip", "hover", "hint", "shortcut"), ALL_PACKS,
                        CatalogOverlayPreviews::tooltipCard, CatalogOverlayPreviews::tooltipDetail),
                entry("teaching-tip", CatalogCategory.OVERLAYS, "TeachingTip", "Teaching Tip",
                        "Non-blocking anchored onboarding callout with icon, copy, and action button.",
                        List.of("teaching", "tip", "callout", "onboarding"), ALL_PACKS,
                        CatalogOverlayPreviews::teachingTipCard, CatalogOverlayPreviews::teachingTipDetail),
                entry("toast", CatalogCategory.OVERLAYS, "ToastHost", "Toast",
                        "Transient Info, Success, Warning, and Error notification triggers.",
                        List.of("toast", "notification", "banner", "feedback"), ALL_PACKS,
                        CatalogOverlayPreviews::toastCard, CatalogOverlayPreviews::toastDetail),

                // --- MATERIAL 3 (20) ---
                entry("m3-fab", CatalogCategory.MATERIAL3, "M3Fab / M3ExtendedFab", "FAB & Extended FAB",
                        "Material Design 3 floating action buttons across sizes, tones, and extended states.",
                        List.of("fab", "floating", "extended", "m3", "material3"), ONLY_M3,
                        WidgetCatalogThemePreviews::m3FabCard, WidgetCatalogThemePreviews::m3FabDetail),
                entry("m3-fab-menu", CatalogCategory.MATERIAL3, "M3FabMenu", "FAB Menu",
                        "Expressive expandable floating action button menu with secondary icon actions.",
                        List.of("fab", "menu", "expressive", "m3"), ONLY_M3,
                        WidgetCatalogThemePreviews::m3FabMenuCard, WidgetCatalogThemePreviews::m3FabMenuDetail),
                entry("m3-split-button", CatalogCategory.MATERIAL3, "M3SplitButton", "Split Button",
                        "Filled, Tonal, and Outlined split buttons pairing a primary action with a menu.",
                        List.of("split", "button", "menu", "expressive", "m3"), ONLY_M3,
                        WidgetCatalogThemePreviews::m3SplitButtonCard, WidgetCatalogThemePreviews::m3SplitButtonDetail),
                entry("m3-loading-indicator", CatalogCategory.MATERIAL3, "M3LoadingIndicator", "Loading Indicator",
                        "Expressive shape-morphing loading indicator (uncontained and contained).",
                        List.of("loading", "morph", "shape", "expressive", "m3"), ONLY_M3,
                        WidgetCatalogThemePreviews::m3LoadingIndicatorCard, WidgetCatalogThemePreviews::m3LoadingIndicatorDetail),
                entry("m3-card", CatalogCategory.MATERIAL3, "M3Card", "M3 Card",
                        "Elevated, Filled, and Outlined Material Design 3 surface containers.",
                        List.of("card", "elevated", "filled", "outlined", "m3"), ONLY_M3,
                        WidgetCatalogThemePreviews::m3CardCard, WidgetCatalogThemePreviews::m3CardDetail),
                entry("m3-list-item", CatalogCategory.MATERIAL3, "M3ListItem", "M3 List Item",
                        "One-, two-, and three-line list rows with overlines, leading icons, and trailing badges.",
                        List.of("list", "item", "row", "overline", "m3"), ONLY_M3,
                        WidgetCatalogThemePreviews::m3ListItemCard, WidgetCatalogThemePreviews::m3ListItemDetail),
                entry("m3-text-field", CatalogCategory.MATERIAL3, "M3TextField", "M3 Text Field",
                        "Filled and Outlined Material Design 3 inputs with supporting text and error states.",
                        List.of("textfield", "filled", "outlined", "input", "m3"), ONLY_M3,
                        WidgetCatalogThemePreviews::m3TextFieldCard, WidgetCatalogThemePreviews::m3TextFieldDetail),
                entry("m3-top-app-bar", CatalogCategory.MATERIAL3, "M3TopAppBar", "Top App Bar",
                        "Center-aligned, Small, Medium, and Large Material 3 app header bars.",
                        List.of("appbar", "header", "topbar", "m3"), ONLY_M3,
                        WidgetCatalogThemePreviews::m3TopAppBarCard, WidgetCatalogThemePreviews::m3TopAppBarDetail),
                entry("m3-navigation", CatalogCategory.MATERIAL3, "M3NavigationBar / Rail / Drawer", "M3 Navigation",
                        "Bottom Navigation Bar, Navigation Rail, and Standard Navigation Drawer.",
                        List.of("navigation", "bar", "rail", "drawer", "m3"), ONLY_M3,
                        WidgetCatalogThemePreviews::m3NavigationCard, WidgetCatalogThemePreviews::m3NavigationDetail),
                entry("m3-divider", CatalogCategory.MATERIAL3, "M3Divider", "M3 Divider",
                        "Full-width, inset, middle-inset, and subheader Material 3 dividers.",
                        List.of("divider", "inset", "subheader", "m3"), ONLY_M3,
                        WidgetCatalogThemePreviews::m3DividerCard, WidgetCatalogThemePreviews::m3DividerDetail),
                entry("m3-tooltip", CatalogCategory.MATERIAL3, "M3Tooltip", "M3 Tooltip",
                        "Plain single-line and Rich multi-line Material 3 tooltips with action links.",
                        List.of("tooltip", "plain", "rich", "m3"), ONLY_M3,
                        WidgetCatalogThemePreviews::m3TooltipCard, WidgetCatalogThemePreviews::m3TooltipDetail),
                entry("m3-toolbar", CatalogCategory.MATERIAL3, "M3Toolbar", "M3 Toolbar",
                        "Docked and Floating (Standard and Vibrant) Material 3 Expressive toolbars.",
                        List.of("toolbar", "docked", "floating", "vibrant", "m3"), ONLY_M3,
                        WidgetCatalogThemePreviews::m3ToolbarCard, WidgetCatalogThemePreviews::m3ToolbarDetail),
                entry("m3-side-sheet", CatalogCategory.MATERIAL3, "M3SideSheet", "M3 Side Sheet",
                        "Co-planar standard side sheet and modal side sheet trigger.",
                        List.of("sidesheet", "sheet", "inspector", "modal", "m3"), ONLY_M3,
                        WidgetCatalogThemePreviews::m3SideSheetCard, WidgetCatalogThemePreviews::m3SideSheetDetail),
                entry("m3-bottom-sheet", CatalogCategory.MATERIAL3, "M3BottomSheet", "M3 Bottom Sheet",
                        "Modal Material 3 bottom sheet trigger inheriting the active ThemeScope.",
                        List.of("bottomsheet", "sheet", "modal", "detent", "m3"), ONLY_M3,
                        WidgetCatalogThemePreviews::m3BottomSheetCard, WidgetCatalogThemePreviews::m3BottomSheetDetail),
                entry("m3-dialog", CatalogCategory.MATERIAL3, "M3Dialog", "M3 Dialog",
                        "Material Design 3 confirmation dialog with tonal scrim and rounded corners.",
                        List.of("dialog", "confirm", "modal", "m3"), ONLY_M3,
                        WidgetCatalogThemePreviews::m3DialogCard, WidgetCatalogThemePreviews::m3DialogDetail),
                entry("m3-snackbar", CatalogCategory.MATERIAL3, "M3Snackbar", "M3 Snackbar",
                        "Inline and dismissible floating Material Design 3 snackbar previews.",
                        List.of("snackbar", "toast", "banner", "m3"), ONLY_M3,
                        WidgetCatalogThemePreviews::m3SnackbarCard, WidgetCatalogThemePreviews::m3SnackbarDetail),
                entry("m3-search", CatalogCategory.MATERIAL3, "M3SearchBar / M3SearchView", "M3 Search",
                        "Elevated Material 3 search bar paired with docked suggestion search view.",
                        List.of("search", "searchbar", "searchview", "suggestions", "m3"), ONLY_M3,
                        WidgetCatalogThemePreviews::m3SearchCard, WidgetCatalogThemePreviews::m3SearchDetail),
                entry("m3-date-picker", CatalogCategory.MATERIAL3, "M3DatePicker", "M3 Date Picker",
                        "Docked, modal single-date, and modal range Material 3 date pickers.",
                        List.of("date", "datepicker", "range", "calendar", "m3"), ONLY_M3,
                        WidgetCatalogThemePreviews::m3DatePickerCard, WidgetCatalogThemePreviews::m3DatePickerDetail),
                entry("m3-time-picker", CatalogCategory.MATERIAL3, "M3TimePicker", "M3 Time Picker",
                        "12-hour and 24-hour radial dial and keyboard Material 3 time pickers.",
                        List.of("time", "timepicker", "clock", "dial", "m3"), ONLY_M3,
                        WidgetCatalogThemePreviews::m3TimePickerCard, WidgetCatalogThemePreviews::m3TimePickerDetail),
                entry("m3-carousel", CatalogCategory.MATERIAL3, "M3Carousel", "M3 Carousel",
                        "Multi-browse, Hero, Center-aligned Hero, and Uncontained masking carousel.",
                        List.of("carousel", "keyline", "hero", "browse", "m3"), ONLY_M3,
                        WidgetCatalogThemePreviews::m3CarouselCard, WidgetCatalogThemePreviews::m3CarouselDetail),
                entry("m3-bottom-app-bar", CatalogCategory.MATERIAL3, "M3BottomAppBar", "M3 Bottom App Bar",
                        "Docked 80dp surfaceContainer bar holding leading actions, optional FAB, and scroll-hide.",
                        List.of("bottomappbar", "appbar", "fab", "scroll", "m3"), ONLY_M3,
                        WidgetCatalogThemePreviews::m3BottomAppBarCard, WidgetCatalogThemePreviews::m3BottomAppBarDetail),

                // --- FLUENT 2 (12) ---
                entry("fluent2-surface", CatalogCategory.FLUENT2, "Fluent2Surface", "Fluent 2 Surfaces",
                        "Mica, Mica Alt, Acrylic Default/Thin/Accent, Card, and Layer materials.",
                        List.of("surface", "mica", "acrylic", "layer", "fluent2"), ONLY_FLUENT2,
                        WidgetCatalogThemePreviews::fluent2SurfaceCard, WidgetCatalogThemePreviews::fluent2SurfaceDetail),
                entry("fluent2-card", CatalogCategory.FLUENT2, "Fluent2Card", "Fluent 2 Card",
                        "8dp rounded Fluent 2 cards with 1px top-lit elevation borders and click state.",
                        List.of("card", "elevation", "border", "fluent2"), ONLY_FLUENT2,
                        WidgetCatalogThemePreviews::fluent2CardCard, WidgetCatalogThemePreviews::fluent2CardDetail),
                entry("fluent2-settings-card", CatalogCategory.FLUENT2, "Fluent2SettingsCard", "Settings Card",
                        "Windows 11 Settings style icon, title, description, and trailing control row.",
                        List.of("settings", "card", "windows", "fluent2"), ONLY_FLUENT2,
                        WidgetCatalogThemePreviews::fluent2SettingsCardCard, WidgetCatalogThemePreviews::fluent2SettingsCardDetail),
                entry("fluent2-expander", CatalogCategory.FLUENT2, "Fluent2Expander", "Expander",
                        "Collapsible Fluent 2 settings expander with header accessory and reveal content.",
                        List.of("expander", "accordion", "settings", "fluent2"), ONLY_FLUENT2,
                        WidgetCatalogThemePreviews::fluent2ExpanderCard, WidgetCatalogThemePreviews::fluent2ExpanderDetail),
                entry("fluent2-info-bar", CatalogCategory.FLUENT2, "Fluent2InfoBar", "Info Bar",
                        "Informational, Success, Warning, and Error WinUI 3 status banners.",
                        List.of("infobar", "alert", "banner", "severity", "fluent2"), ONLY_FLUENT2,
                        WidgetCatalogThemePreviews::fluent2InfoBarCard, WidgetCatalogThemePreviews::fluent2InfoBarDetail),
                entry("fluent2-nav-item", CatalogCategory.FLUENT2, "Fluent2NavItem", "Navigation Item",
                        "WinUI 3 NavigationView row with leading 3dp × 16dp vertical accent indicator pill.",
                        List.of("nav", "navigation", "item", "pill", "fluent2"), ONLY_FLUENT2,
                        WidgetCatalogThemePreviews::fluent2NavItemCard, WidgetCatalogThemePreviews::fluent2NavItemDetail),
                entry("fluent2-text", CatalogCategory.FLUENT2, "Fluent2Text", "Typography Ramp",
                        "WinUI 3 Caption, Body, Subtitle, Title, Title Large, and Display type roles.",
                        List.of("text", "typography", "ramp", "scale", "fluent2"), ONLY_FLUENT2,
                        WidgetCatalogThemePreviews::fluent2TextCard, WidgetCatalogThemePreviews::fluent2TextDetail),
                entry("fluent2-navigation-view", CatalogCategory.FLUENT2, "Fluent2NavigationView", "Navigation View",
                        "Responsive WinUI 3 navigation shell with Auto/Left/Compact/Minimal/Top modes.",
                        List.of("navigation", "shell", "pane", "hierarchy", "fluent2"), ONLY_FLUENT2,
                        WidgetCatalogThemePreviews::fluent2NavigationViewCard, WidgetCatalogThemePreviews::fluent2NavigationViewDetail),
                entry("fluent2-content-dialog", CatalogCategory.FLUENT2, "Fluent2ContentDialog", "Content Dialog",
                        "Two-zone WinUI 3 modal dialog with equal-width action row and default Enter key.",
                        List.of("dialog", "contentdialog", "modal", "confirm", "fluent2"), ONLY_FLUENT2,
                        WidgetCatalogThemePreviews::fluent2ContentDialogCard, WidgetCatalogThemePreviews::fluent2ContentDialogDetail),
                entry("fluent2-flyout", CatalogCategory.FLUENT2, "Fluent2Flyout", "Flyout",
                        "Anchored 8dp Acrylic flyout and menu flyout with fade presence transition.",
                        List.of("flyout", "popover", "menu", "acrylic", "fluent2"), ONLY_FLUENT2,
                        WidgetCatalogThemePreviews::fluent2FlyoutCard, WidgetCatalogThemePreviews::fluent2FlyoutDetail),
                entry("fluent2-list-item", CatalogCategory.FLUENT2, "Fluent2ListItem", "List Item",
                        "WinUI 3 36dp selectable row with inset hover fill and vertical Accent pill.",
                        List.of("list", "item", "row", "pill", "fluent2"), ONLY_FLUENT2,
                        WidgetCatalogThemePreviews::fluent2ListItemCard, WidgetCatalogThemePreviews::fluent2ListItemDetail),
                entry("fluent2-persona", CatalogCategory.FLUENT2, "Fluent2Persona", "Persona",
                        "Contact summary combining Avatar, presence status badge, and metadata stack.",
                        List.of("persona", "avatar", "contact", "presence", "fluent2"), ONLY_FLUENT2,
                        WidgetCatalogThemePreviews::fluent2PersonaCard, WidgetCatalogThemePreviews::fluent2PersonaDetail));
    }
}
