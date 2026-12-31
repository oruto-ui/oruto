package org.glavo.oruto.example.gallery;

import org.glavo.oruto.widgets.PresentationDetent;
import org.glavo.oruto.scene.GlyphHintingMode;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorManagementPolicy;
import org.glavo.oruto.base.color.ToneMappingMode;
import org.glavo.oruto.base.reactive.BooleanSignal;
import org.glavo.oruto.base.reactive.EffectScope;
import org.glavo.oruto.base.reactive.FloatSignal;
import org.glavo.oruto.base.reactive.IntSignal;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.control.RangeSlider;
import org.glavo.oruto.core.widgets.ImageFit;
import org.glavo.oruto.devtools.reload.ReloadableStateRegistry;
import org.glavo.oruto.image.ImageFormat;
import org.glavo.oruto.scene.ImageSampling;
import org.glavo.oruto.spi.gpu.SwapchainColorMode;
import org.glavo.oruto.theme.fluent2.Fluent2Theme;
import org.glavo.oruto.theme.material3.Material3MotionScheme;
import org.glavo.oruto.theme.material3.Material3Theme;
import org.glavo.oruto.theme.material3.color.Material3SchemeVariant;
import org.glavo.oruto.theme.spectrum2.Spectrum2Accent;
import org.glavo.oruto.theme.spectrum2.Spectrum2Appearance;
import org.glavo.oruto.theme.spectrum2.Spectrum2Theme;
import org.glavo.oruto.widgets.CheckState;
import org.glavo.oruto.widgets.DateRange;
import org.glavo.oruto.core.toast.ToastController;
import org.glavo.oruto.core.toast.ToastRequest;
import org.glavo.oruto.widgets.collection.SelectionMode;
import org.glavo.oruto.widgets.collection.SelectionModel;
import org.glavo.oruto.widgets.editor.PieceTableDocument;
import org.glavo.oruto.theme.Density;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.theme.Themes;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;
import org.glavo.oruto.text.WritingMode;
import java.util.Set;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Shared reactive state for Oruto Gallery surviving page switches, theme updates, locale changes, and hot remounts.
@NotNullByDefault
final class GalleryState {
    /// Overview landing exhibition room.
    static final int PAGE_OVERVIEW = 0;
    /// Design System room combining forms, components, overlays, and live tokens.
    static final int PAGE_DESIGN = 1;
    /// Variable typography, rich text, OpenType, and orthogonal writing modes room.
    static final int PAGE_TYPOGRAPHY = 2;
    /// Data & Editing room hosting the 25k explorer, slivers, board/stream, editor, and charts.
    static final int PAGE_DATA = 3;
    /// Graphics & 3D room hosting motion, composition, 3D/SVG studios, glass/HDR, and codecs.
    static final int PAGE_GRAPHICS = 4;
    /// Hybrid & Platform room hosting WebView, Terminal, Media, and desktop integration.
    static final int PAGE_PLATFORM = 5;
    /// Standalone multi-theme Widget Catalog room cataloging every standard and theme-exclusive control.
    static final int PAGE_CATALOG = 6;
    /// Number of top-level showcase rooms.
    static final int PAGE_COUNT = 7;

    /// Design System tab indices.
    static final int DESIGN_TAB_FORM = 0;
    /// Design System components and overlays tab index.
    static final int DESIGN_TAB_COMPONENTS = 1;
    /// Design System pickers and tokens tab index.
    static final int DESIGN_TAB_TOKENS = 2;
    /// Design System Material Design 3 showcase tab index.
    static final int DESIGN_TAB_MATERIAL3 = 3;

    /// Data & Editing tab indices.
    static final int DATA_TAB_EXPLORER = 0;
    /// Data & Editing sliver feed tab index.
    static final int DATA_TAB_SLIVERS = 1;
    /// Data & Editing board and live stream tab index.
    static final int DATA_TAB_WORKSPACE = 2;
    /// Data & Editing code editor tab index.
    static final int DATA_TAB_EDITOR = 3;
    /// Data & Editing interactive charts tab index.
    static final int DATA_TAB_CHARTS = 4;
    /// Data & Editing Rich Writer document showcase tab index.
    static final int DATA_TAB_WRITER = 5;

    /// Graphics & 3D tab indices.
    static final int GRAPHICS_TAB_MOTION = 0;
    /// Graphics & 3D viewport, SVG, and vector lab tab index.
    static final int GRAPHICS_TAB_STUDIO = 1;
    /// Graphics & 3D optical glass and HDR tab index.
    static final int GRAPHICS_TAB_GLASS = 2;
    /// Graphics & 3D codecs and benchmark tab index.
    static final int GRAPHICS_TAB_CODECS = 3;

    /// Hybrid & Platform tab indices.
    static final int PLATFORM_TAB_WEBVIEW = 0;
    /// Hybrid & Platform terminal tab index.
    static final int PLATFORM_TAB_TERMINAL = 1;
    /// Hybrid & Platform media player tab index.
    static final int PLATFORM_TAB_MEDIA = 2;
    /// Hybrid & Platform desktop integration tab index.
    static final int PLATFORM_TAB_DESKTOP = 3;

    /// Number of deterministically generated virtualized catalog entries.
    static final int CATALOG_SIZE = 25_000;
    /// Default scaling budget interval in Controls & Forms.
    static final RangeSlider.Range DEFAULT_BUDGET = new RangeSlider.Range(20, 75);

    /// Immutable entry backing the virtualized explorer table, tree filter, and marquee grid.
    @NotNullByDefault
    record CatalogEntry(int id, String name, String module, String category, String folder,
                        int footprintKb, float latencyMs, String status) {}

    /// Immutable row backing the end-anchored VirtualList event stream.
    @NotNullByDefault
    record StreamEvent(long seq, String timestamp, String level, String source, String message) {}

    /// Immutable task card backing the drag-and-drop Kanban board in Collections.
    @NotNullByDefault
    record TaskCard(String id, String title, String tag) {}

    /// Initial Backlog cards for the Kanban drag-and-drop showcase.
    private static final @Unmodifiable List<TaskCard> DEFAULT_BACKLOG = List.of(
            new TaskCard("t1", "Audit focus ring tokens", "Design"),
            new TaskCard("t2", "Profile sparse strip batching", "GPU"),
            new TaskCard("t3", "Document DragManager invariants", "Docs"));

    /// Initial In Progress cards for the Kanban drag-and-drop showcase.
    private static final @Unmodifiable List<TaskCard> DEFAULT_IN_PROGRESS = List.of(
            new TaskCard("t4", "In-app drag & drop engine", "Core"),
            new TaskCard("t5", "Auto-scroll edge hot-zones", "Input"));

    /// Initial Done cards for the Kanban drag-and-drop showcase.
    private static final @Unmodifiable List<TaskCard> DEFAULT_DONE = List.of(
            new TaskCard("t6", "ColorPicker OKLCH support", "Widgets"));

    /// Editable owner overrides keyed by CatalogEntry ID (avoids regenerating all 25,000 entries on edit).
    private final java.util.Map<Integer, String> ownerOverrides = new java.util.concurrent.ConcurrentHashMap<>();
    /// Incremented whenever an entry owner is edited inline in the Explorer VirtualTable.
    final IntSignal ownerRevision = Signal.ofInt(0);

    /// Returns the display owner label for a catalog entry ID.
    String ownerOf(CatalogEntry entry) {
        @Nullable String override = ownerOverrides.get(entry.id());
        if (override != null) return override;
        return switch (Math.floorMod(entry.id(), 4)) {
            case 0 -> "Core Team";
            case 1 -> "Graphics";
            case 2 -> "Platform";
            default -> "Design Sys";
        };
    }

    /// Persists an inline owner edit for the specified catalog entry ID.
    void setOwner(int id, String owner) {
        String trimmed = owner.trim();
        if (!trimmed.isEmpty()) {
            ownerOverrides.put(id, trimmed);
            ownerRevision.inc();
        }
    }

    /// Backlog column items for the Kanban board.
    final Signal<List<TaskCard>> kanbanBacklog = Signal.of(DEFAULT_BACKLOG);
    /// In Progress column items for the Kanban board.
    final Signal<List<TaskCard>> kanbanInProgress = Signal.of(DEFAULT_IN_PROGRESS);
    /// Done column items for the Kanban board.
    final Signal<List<TaskCard>> kanbanDone = Signal.of(DEFAULT_DONE);

    /// Returns the column signal for a stable board column index (0 = Backlog, 1 = In Progress, 2 = Done).
    Signal<List<TaskCard>> kanbanColumn(int column) {
        return switch (column) {
            case 0 -> kanbanBacklog;
            case 1 -> kanbanInProgress;
            default -> kanbanDone;
        };
    }

    /// Moves a task card to {@code targetColumn} at optional {@code beforeId} insertion point (or tail if null).
    void moveTask(String taskId, int targetColumn, @Nullable String beforeId) {
        if (taskId.equals(beforeId)) return;
        @Nullable TaskCard found = null;
        var columns = List.of(kanbanBacklog, kanbanInProgress, kanbanDone);
        for (var col : columns) {
            var current = col.peek();
            for (var card : current) {
                if (card.id().equals(taskId)) {
                    found = card;
                    var next = new ArrayList<>(current);
                    next.remove(card);
                    col.set(List.copyOf(next));
                    break;
                }
            }
            if (found != null) break;
        }
        if (found == null) return;
        var dest = kanbanColumn(targetColumn);
        var next = new ArrayList<>(dest.peek());
        int insertAt = next.size();
        if (beforeId != null) {
            for (int i = 0; i < next.size(); i++) {
                if (next.get(i).id().equals(beforeId)) {
                    insertAt = i;
                    break;
                }
            }
        }
        next.add(insertAt, found);
        dest.set(List.copyOf(next));
    }

    /// Restores the default Kanban board task distribution.
    void resetKanban() {
        kanbanBacklog.set(DEFAULT_BACKLOG);
        kanbanInProgress.set(DEFAULT_IN_PROGRESS);
        kanbanDone.set(DEFAULT_DONE);
    }

    // --- Shell & Runtime ---

    /// Preferred direction for Chinese text.
    final BooleanSignal chineseVertical = Signal.ofBoolean(false);
    /// Language source consulted on reactivation and when selecting Automatic.
    private Supplier<Locale> displayLocale = () -> Locale.getDefault(Locale.Category.DISPLAY);
    /// Resolved UI display language, independent of edited documents.
    final Signal<Locale> locale = Signal.of(displayLanguage());
    /// Active global interface font family ("system-ui", generic family, or installed/loaded family name).
    final Signal<String> uiFontFamily = Signal.of("system-ui");
    /// Active specimen font family for Typography & i18n, or empty string for automatic variable default.
    final Signal<String> specimenFontFamily = Signal.of("");
    /// Active monospace font family for Code Editor ("monospace" uses automatic coding font fallback).
    final Signal<String> editorFontFamily = Signal.of("monospace");
    /// Revision counter incremented when runtime font files are added to the catalog.
    final IntSignal fontCatalogRevision = Signal.ofInt(0);
    /// Available control skin families.
    @NotNullByDefault
    enum ThemePack {
        /// Built-in Oruto styles.
        ORUTO,
        /// Adobe Spectrum 2 styles.
        SPECTRUM2,
        /// Material Design 3 styles and dynamic HCT color tokens.
        MATERIAL3,
        /// Microsoft Fluent 2 styles, elevation borders, and reactive Acrylic surfaces.
        FLUENT2;

        /// Localized family name for menus and pickers.
        String label(StudioMessages m) {
            return switch (this) {
                case ORUTO -> m.themeOruto();
                case SPECTRUM2 -> m.themeSpectrum();
                case MATERIAL3 -> m.themeMaterial3();
                case FLUENT2 -> m.themeFluent2();
            };
        }
    }

    /// Preset Windows accent swatches exposed when Fluent 2 is selected.
    static final @Unmodifiable List<Color> FLUENT2_ACCENTS = List.of(
            Color.argb8(0xFF0067C0), // Windows Blue
            Color.argb8(0xFF0078D4), // Fluent Azure
            Color.argb8(0xFF008272), // Teal
            Color.argb8(0xFF107C10), // Green
            Color.argb8(0xFF744DA9), // Iris
            Color.argb8(0xFFC42B1C)  // Crimson
    );

    /// Preset Material 3 seed color swatches exposed in theme pickers.
    static final @Unmodifiable List<Color> M3_SEEDS = List.of(
            Color.argb8(0xFF6750A4), // Purple
            Color.argb8(0xFF1A73E8), // Blue
            Color.argb8(0xFF006A6A), // Teal
            Color.argb8(0xFF386A20), // Green
            Color.argb8(0xFF9A4522), // Orange
            Color.argb8(0xFFB3261E), // Red
            Color.argb8(0xFF984061)  // Pink
    );

    /// Active skin family, independent of the system color scheme.
    final Signal<ThemePack> themePack = Signal.of(ThemePack.ORUTO);
    /// Selected color scheme, including the Spectrum-only workstation palette.
    final Signal<Spectrum2Appearance> appearance = Signal.of(Spectrum2Appearance.LIGHT);
    /// Non-Spectrum packs display Dark while preserving the user's Darkest preference for Spectrum.
    final ReadableSignal<Spectrum2Appearance> effectiveAppearance = Signal.computed(() ->
            appearance.get() == Spectrum2Appearance.DARKEST && themePack.get() != ThemePack.SPECTRUM2
                    ? Spectrum2Appearance.DARK : appearance.get());
    /// Remember the Spectrum accent while another theme pack is in use.
    final Signal<Spectrum2Accent> s2Accent = Signal.of(Spectrum2Accent.BLUE);
    /// Window-modal catalog confirmation.
    final BooleanSignal m3DialogOpen = Signal.ofBoolean(false);
    /// Requested position of the catalog's modal sheet (`null` while hidden).
    final Signal<@Nullable PresentationDetent> m3SheetDetent = Signal.of(null);
    /// Current floating notification, empty while hidden.
    final Signal<String> m3SnackbarMessage = Signal.of("");
    /// Whether the Material 3 modal date picker is open.
    final BooleanSignal m3DatePickerOpen = Signal.ofBoolean(false);
    /// Whether the Material 3 modal date range picker is open.
    final BooleanSignal m3RangePickerOpen = Signal.ofBoolean(false);
    /// Selected single date for the Material 3 date picker showcase.
    final Signal<@Nullable LocalDate> m3SelectedDate = Signal.of(LocalDate.of(2026, 10, 14));
    /// Selected date range for the Material 3 range picker showcase.
    final Signal<@Nullable DateRange> m3SelectedRange = Signal.of(
            new DateRange(LocalDate.of(2026, 10, 10), LocalDate.of(2026, 10, 18)));
    /// Whether the Material 3 modal time picker is open.
    final BooleanSignal m3TimePickerOpen = Signal.ofBoolean(false);
    /// Whether the Material 3 time picker uses 24-hour dial mode.
    final BooleanSignal m3Time24h = Signal.ofBoolean(false);
    /// Selected time for the Material 3 time picker showcase.
    final Signal<java.time.LocalTime> m3SelectedTime = Signal.of(java.time.LocalTime.of(9, 30));
    /// Whether the Material 3 modal side sheet is open.
    final BooleanSignal m3ModalSideSheetOpen = Signal.ofBoolean(false);

    /// Active Material 3 seed color when not following the OS accent.
    final Signal<Color> m3Seed = Signal.of(Material3Theme.DEFAULT_SEED);
    /// Whether Material 3 uses the reported OS/wallpaper accent color.
    final BooleanSignal m3UseSystemAccent = Signal.ofBoolean(false);
    /// Most recent host OS accent color reported by `SystemAppearance`.
    final Signal<@Nullable Color> systemAccent = Signal.of(null);
    /// Active Material 3 dynamic scheme variant.
    final Signal<Material3SchemeVariant> m3Variant = Signal.of(Material3SchemeVariant.TONAL_SPOT);
    /// Whether Material 3 uses the Expressive motion scheme.
    final BooleanSignal m3Expressive = Signal.ofBoolean(false);
    /// Active Material 3 continuous contrast level (`0.0` Standard, `0.5` Medium, `1.0` High).
    final Signal<Double> m3Contrast = Signal.of(0.0);
    /// Active custom Windows accent seed for Fluent 2 (null uses preset default).
    final Signal<@Nullable Color> fluent2Accent = Signal.of(null);
    /// Updates the Fluent 2 accent color and switches into the Fluent 2 theme pack.
    void selectFluent2Accent(@Nullable Color accent) {
        fluent2Accent.set(accent);
        themePack.set(ThemePack.FLUENT2);
    }
    /// Target size is shared across theme packs.
    final Signal<Density> density = Signal.of(Density.COMFORTABLE);
    /// One live theme binding shared by shell chrome, workspace and inspector.
    final ReadableSignal<Theme> theme = Signal.computed(() ->
            buildTheme(themePack.get(), appearance.get(), density.get()));

    /// Builds a theme for the supplied pack, appearance, and density using the gallery's current accents.
    Theme buildTheme(ThemePack pack, Spectrum2Appearance app, Density targetDensity) {
        return buildTheme(pack, app, targetDensity, m3Expressive.get());
    }

    /// Builds a theme with an explicit Material 3 expressive motion override for local {@code ThemeScope} previews.
    Theme buildTheme(ThemePack pack, Spectrum2Appearance app, Density targetDensity, boolean expressiveOverride) {
        if (pack == ThemePack.SPECTRUM2) {
            return Spectrum2Theme.of(app, s2Accent.get(), targetDensity);
        }
        ThemeAppearance mode = switch (app) {
            case LIGHT -> ThemeAppearance.LIGHT;
            case DARK, DARKEST -> ThemeAppearance.DARK;
            case HIGH_CONTRAST -> ThemeAppearance.HIGH_CONTRAST;
        };
        if (pack == ThemePack.MATERIAL3) {
            @Nullable Color osAccent = systemAccent.get();
            Color seed = m3UseSystemAccent.get() && osAccent != null ? osAccent : m3Seed.get();
            double contrast = mode == ThemeAppearance.HIGH_CONTRAST ? 1.0 : m3Contrast.get();
            var motion = expressiveOverride ? Material3MotionScheme.EXPRESSIVE : Material3MotionScheme.STANDARD;
            return Material3Theme.of(mode, seed, m3Variant.get(), contrast, motion, targetDensity);
        }
        if (pack == ThemePack.FLUENT2) {
            return Fluent2Theme.of(mode, fluent2Accent.get(), targetDensity);
        }
        Theme preset = switch (mode) {
            case LIGHT -> Themes.light();
            case DARK -> Themes.dark();
            case HIGH_CONTRAST -> Themes.highContrast();
        };
        return preset.withDensity(targetDensity);
    }

    // --- Widget Catalog Room ---

    /// Active category identifier in the standalone Widget Catalog room.
    final Signal<String> catalogCategory = Signal.of("actions");
    /// Whether the currently active Widget Catalog category subtree is expanded in the directory tree.
    final BooleanSignal catalogCategoryExpanded = Signal.ofBoolean(true);
    /// Selected control entry ID for Detail mode, or null for Category Grid mode.
    final Signal<@Nullable String> catalogSelectedId = Signal.of(null);
    /// Search query filtering Widget Catalog categories and entries.
    final Signal<String> widgetCatalogSearch = Signal.of("");
    /// Local theme pack override for Widget Catalog previews (null follows global {@link #themePack}).
    final Signal<@Nullable ThemePack> catalogThemeOverride = Signal.of(null);
    /// Local appearance override for Widget Catalog previews (null follows global {@link #appearance}).
    final Signal<@Nullable Spectrum2Appearance> catalogAppearanceOverride = Signal.of(null);
    /// Local density override for Widget Catalog previews (null follows global {@link #density}).
    final Signal<@Nullable Density> catalogDensityOverride = Signal.of(null);
    /// Whether the Widget Catalog displays the 4-theme side-by-side comparison matrix.
    final BooleanSignal catalogCompareMode = Signal.ofBoolean(false);
    /// Whether interactive controls inside the Widget Catalog preview stage are disabled.
    final BooleanSignal catalogDisabled = Signal.ofBoolean(false);
    /// Whether continuous motion previews inside the Widget Catalog are enabled (off by default for zero idle cost).
    final BooleanSignal catalogAnimate = Signal.ofBoolean(false);
    /// Local Material 3 expressive toggle used when {@link #catalogThemeOverride} selects Material 3.
    final BooleanSignal catalogExpressive = Signal.ofBoolean(false);
    /// Whether Compare mode renders full detail previews instead of compact card previews.
    final BooleanSignal catalogCompareDetail = Signal.ofBoolean(false);
    /// Most recent interactive event emitted by a Widget Catalog preview control.
    final Signal<String> catalogLastEvent = Signal.of("");
    /// Whether OS appearance changes override manual theme selection.
    final Signal<Boolean> followSystem = Signal.of(true);
    /// Active navigation rail destination index.
    final Signal<Integer> page = Signal.of(PAGE_OVERVIEW);
    /// Active tab index within the Design System room.
    final Signal<Integer> designTab = Signal.of(DESIGN_TAB_FORM);
    /// Active tab index within the Data & Editing room.
    final Signal<Integer> dataTab = Signal.of(DATA_TAB_EXPLORER);
    /// Active mode within the Board & Stream tab (0 = Kanban board, 1 = Live stream).
    final Signal<Integer> dataWorkspaceMode = Signal.of(0);
    /// Active tab index within the Graphics & 3D room.
    final Signal<Integer> graphicsTab = Signal.of(GRAPHICS_TAB_MOTION);
    /// Active tab index within the Hybrid & Platform room.
    final Signal<Integer> platformTab = Signal.of(PLATFORM_TAB_WEBVIEW);
    /// Whether the compact navigation drawer is currently open.
    final BooleanSignal navDrawerOpen = Signal.ofBoolean(false);
    /// Whether the desktop wide sidebar rail is currently expanded.
    final BooleanSignal sidebarExpanded = Signal.ofBoolean(true);
    /// Effective renderer identifier reflecting active device or fallback.
    final Signal<String> backendId = Signal.of("cpu");
    /// Optional physical GPU adapter index disambiguating same-backend multi-GPU choices.
    final Signal<@Nullable Integer> backendAdapterIndex = Signal.of(null);
    /// Contextual message shown in the bottom status strip.
    final Signal<String> statusMessage = Signal.of("");
    /// Gallery-wide toast notification queue.
    final ToastController toasts = new ToastController();
    /// Remote live mirror observer count.
    final IntSignal viewers = Signal.ofInt(0);
    /// Remote live mirror interactive controller count.
    final IntSignal controllers = Signal.ofInt(0);
    /// Whether remote browser mirroring is enabled for this session.
    boolean mirroring;
    /// Whether this window is interactive (false during automated smoke and preview runs).
    boolean interactive = true;
    /// Callback refreshing renderer rasterization hints after text settings change.
    Runnable refreshText = () -> {};
    /// Callback opening or focusing the secondary cross-window synced inspector.
    Runnable openSyncedInspector = () -> {};
    /// Enables optional horizontal RGB LCD subpixel text rendering.
    final BooleanSignal lcd = Signal.ofBoolean(false);
    /// Grid fitting policy for the active presenter.
    final Signal<GlyphHintingMode> hinting = Signal.of(GlyphHintingMode.NONE);
    /// Whether manual language selection locks out automatic display locale syncing.
    private final Signal<Boolean> automatic = Signal.of(true);

    // --- Overview Hero Animation ---

    /// Whether the Overview ambient hero canvas is animating at 60 Hz.
    final Signal<Boolean> heroAnimating = Signal.of(true);
    /// Phase angle in radians driving the Overview ambient wave bars.
    final FloatSignal heroPhase = Signal.ofFloat(0f);

    // --- Controls & Forms ---

    /// Editable project name in the workspace settings form.
    final Signal<String> projectName = Signal.of("Oruto Desktop App");
    /// Shared form and drawer notes.
    final Signal<String> projectNotes = Signal.of("");
    /// Worker count slider value in Controls & Forms.
    final Signal<Double> workers = Signal.of(8d);
    /// Filter query text in Controls & Forms.
    final Signal<String> filter = Signal.of("");
    /// Masked access key string in the workspace settings form.
    final Signal<String> accessKey = Signal.of("");
    /// Selected environment key.
    final Signal<String> environment = Signal.of("prod");
    /// Selected deployment tier key.
    final Signal<String> tier = Signal.of("standard");
    /// Whether optional telemetry module is enabled.
    final Signal<Boolean> featTelemetry = Signal.of(true);
    /// Whether optional edge caching module is enabled.
    final Signal<Boolean> featCaching = Signal.of(false);
    /// Derived tri-state checkbox value aggregating optional modules.
    final ReadableSignal<CheckState> allFeaturesState = Signal.computed(() -> {
        boolean a = featTelemetry.get();
        boolean b = featCaching.get();
        if (a && b) return CheckState.CHECKED;
        if (!a && !b) return CheckState.UNCHECKED;
        return CheckState.INDETERMINATE;
    });
    /// Whether live configuration sync is active.
    final Signal<Boolean> showNotice = Signal.of(true);
    final Signal<Boolean> showEdgeTag = Signal.of(true);
    final BooleanSignal liveSync = Signal.ofBoolean(true);
    /// Whether strict schema validation is active.
    final BooleanSignal strictMode = Signal.ofBoolean(false);
    /// Alert threshold percentage.
    final Signal<Float> alertThreshold = Signal.of(72f);
    /// Dual-thumb scaling range bounds.
    final Signal<RangeSlider.Range> budgetRange = Signal.of(DEFAULT_BUDGET);
    /// Selected accent color preview in Pickers & Display.
    final Signal<Color> accentPreview = Signal.of(Color.argb8(0xff3b82f6));
    /// Selected single release date in Pickers & Display.
    final Signal<@Nullable LocalDate> releaseDate = Signal.of(LocalDate.of(2026, 12, 25));
    /// Selected sprint date interval in Pickers & Display.
    final Signal<@Nullable DateRange> sprintRange = Signal.of(
            new DateRange(LocalDate.of(2026, 12, 21), LocalDate.of(2026, 12, 27)));
    /// Switches the display preview card between Skeleton loading placeholders and EmptyState.
    final BooleanSignal loadingPreview = Signal.ofBoolean(false);
    /// Latest interactive control feedback badge label.
    final Signal<String> lastControlEvent = Signal.of("");

    // --- Typography Playground ---

    /// Editable headline rendered inside the variable font specimen.
    final Signal<String> typeHeadline = Signal.of(defaultTypeHeadline(), "typography.headline");
    /// Variable font weight axis value (100..900).
    final Signal<Float> typeWeight = Signal.of(600f);
    /// Specimen font size in logical pixels (14..44).
    final Signal<Float> typeSize = Signal.of(28f);
    /// Variable font stretch percentage (75..125).
    final Signal<Float> typeStretch = Signal.of(100f);
    /// Whether italic style is enabled on the specimen.
    final BooleanSignal typeItalic = Signal.ofBoolean(false);
    /// Whether automatic optical sizing is enabled on the specimen.
    final BooleanSignal typeOpticalSizing = Signal.ofBoolean(true);
    /// OpenType contextual alternates toggle.
    final BooleanSignal otCalt = Signal.ofBoolean(true);
    /// OpenType standard ligatures toggle.
    final BooleanSignal otLiga = Signal.ofBoolean(true);
    /// OpenType tabular numerals toggle.
    final BooleanSignal otTnum = Signal.ofBoolean(false);
    /// Adjustable column width for the live hyphenation demo.
    final Signal<Float> hyphenColumnWidth = Signal.of(220f);

    // --- Collections (Lazily Generated) ---

    /// Cached 25,000-item catalog initialized only when first accessed to minimize startup heap.
    private @Nullable @Unmodifiable List<CatalogEntry> catalogCache;
    /// Case-insensitive search query for the catalog explorer.
    final Signal<String> catalogSearch = Signal.of("");
    /// Active folder or category filter key.
    final Signal<String> catalogFolder = Signal.of("All");
    /// Whether the explorer renders the marquee grid instead of the sortable table.
    final Signal<Boolean> catalogGridView = Signal.of(false);
    /// Starred catalog item identifiers surviving filter changes.
    final Signal<@Unmodifiable Set<Integer>> starredIds = Signal.of(Set.of(1, 5, 11, 24));
    /// Single-row selection model backing the virtual table.
    final SelectionModel<Object> tableSelection = new SelectionModel<>(SelectionMode.SINGLE);
    /// Multi-item selection model backing the virtual grid.
    final SelectionModel<Object> gridSelection = new SelectionModel<>(SelectionMode.MULTIPLE);
    /// Folder tree selection model driving category filtering.
    final SelectionModel<Object> treeSelection = new SelectionModel<>(SelectionMode.SINGLE);
    /// Derived filtered catalog subset.
    final ReadableSignal<@Unmodifiable List<CatalogEntry>> filteredEntries = Signal.computed(this::computeFiltered);
    /// Monotonic event sequence counter for the live event stream.
    private long streamSeq;
    /// Live event entries displayed inside the end-anchored VirtualList.
    final Signal<@Unmodifiable List<StreamEvent>> streamEvents = Signal.of(List.of());
    /// Whether the event stream auto-appends entries periodically while mounted.
    final BooleanSignal streamAuto = Signal.ofBoolean(false);

    // --- Editor ---

    /// Independent of the JSON editor, including its undo history.
    final PieceTableDocument markdownDocument = new PieceTableDocument(GalleryState.DEFAULT_MARKDOWN);
    final IntSignal markdownRevision = Signal.ofInt(0);
    final BooleanSignal webViewLensVisible = Signal.ofBoolean(false);
    final BooleanSignal webViewOsrAnimating = Signal.ofBoolean(false);

    /// Retained piece-table document preserved across page and language changes.
    final PieceTableDocument document = new PieceTableDocument(initialDocument());
    /// Revision counter notifying KPI tiles on every document mutation.
    final IntSignal documentRevision = Signal.ofInt(0);

    // --- Graphics & Motion ---

    /// Optical glass Gaussian blur radius.
    final Signal<Float> glassBlur = Signal.of(1.2f);
    /// Optical glass refraction offset.
    final Signal<Float> glassRefraction = Signal.of(28.0f);
    /// Optical glass chromatic dispersion strength.
    final Signal<Float> glassDispersion = Signal.of(4.0f);
    /// Whether the fluid triangle mesh animates continuously.
    final BooleanSignal meshAnimated = Signal.ofBoolean(false);
    /// Number of primitives drawn by the real-time stress benchmark.
    final Signal<Integer> benchCount = Signal.of(500);
    /// Whether the real-time stress benchmark is actively running.
    final Signal<Boolean> benchRunning = Signal.of(false);
    /// Active spring/tween motion playground preset index.
    final Signal<Integer> motionPreset = Signal.of(0);
    /// Selected image codec format for the oruto-image showcase.
    final Signal<ImageFormat> imageFormat = Signal.of(ImageFormat.PNG);
    /// Selected image fit mode for the oruto-image showcase.
    final Signal<ImageFit> imageFit = Signal.of(ImageFit.CONTAIN);
    /// Selected image sampling mode for the oruto-image showcase.
    final Signal<org.glavo.oruto.scene.ImageSampling> imageSampling = Signal.of(org.glavo.oruto.scene.ImageSampling.LINEAR);
    /// Active color-management policy for the Wide Gamut & HDR showcase.
    final Signal<ColorManagementPolicy> colorPolicy = Signal.of(ColorManagementPolicy.MANAGED);
    /// Active tone-mapping operator for the Wide Gamut & HDR showcase.
    final Signal<ToneMappingMode> toneMapping = Signal.of(ToneMappingMode.BT2408);
    /// Active swapchain presentation color mode reported by the presenter.
    final Signal<SwapchainColorMode> swapchainColorMode = Signal.of(SwapchainColorMode.SDR_SRGB);

    /// Initializes reactive bindings without allocating the large catalog eagerly.
    GalleryState() {
        markdownDocument.onChange(markdownRevision::inc);
        document.onChange(documentRevision::inc);
        treeSelection.selectSingle("All");
        tableSelection.selectSingle(1);
        appendStreamEvents(36);
    }

    boolean isChinese() { return "zh".equals(locale.peek().getLanguage()); }

    /// The writing preference applies only while Chinese is selected.
    WritingMode writingMode() {
        if ("Mong".equals(locale.peek().getScript())) return WritingMode.VERTICAL_LR;
        return isChinese() && chineseVertical.peek() ? WritingMode.VERTICAL_RL : WritingMode.HORIZONTAL_TB;
    }

    boolean vertical() { return writingMode().isVertical(); }
    boolean verticalRl() { return writingMode() == WritingMode.VERTICAL_RL; }

    void setChineseVertical(boolean enabled) {
        if (enabled && !isChinese()) selectLanguage(Locale.SIMPLIFIED_CHINESE);
        chineseVertical.set(enabled);
    }

    /// Subscribes the calling reactive scope to locale changes and returns the bundle.
    StudioMessages messages() {
        return StudioMessages.forLocale(locale.get());
    }

    /// Maps platform color schemes to the three appearances shared by both packs.
    void setAppearance(ThemeAppearance value) {
        appearance.set(switch (value) {
            case LIGHT -> Spectrum2Appearance.LIGHT;
            case DARK -> Spectrum2Appearance.DARK;
            case HIGH_CONTRAST -> Spectrum2Appearance.HIGH_CONTRAST;
        });
    }

    /// A manual color scheme overrides OS tracking until Follow OS is selected again.
    void selectAppearance(Spectrum2Appearance value) {
        followSystem.set(false);
        if (value == Spectrum2Appearance.DARKEST) themePack.set(ThemePack.SPECTRUM2);
        appearance.set(value);
    }

    /// Selecting a Spectrum accent activates its skin family without changing OS tracking.
    void selectAccent(Spectrum2Accent accent) {
        s2Accent.set(accent);
        themePack.set(ThemePack.SPECTRUM2);
    }

    /// Selects a Material 3 seed color and activates the Material 3 theme pack.
    void selectM3Seed(Color seed) {
        m3UseSystemAccent.set(false);
        m3Seed.set(seed);
        themePack.set(ThemePack.MATERIAL3);
    }

    /// Enables Material 3 dynamic seeding from the host OS/wallpaper accent color.
    void selectM3SystemAccent() {
        m3UseSystemAccent.set(true);
        themePack.set(ThemePack.MATERIAL3);
    }

    /// Localized appearance for theme selectors.
    static String appearanceLabel(Spectrum2Appearance value, StudioMessages m) {
        return switch (value) {
            case LIGHT -> m.light();
            case DARK -> m.dark();
            case DARKEST -> m.darkest();
            case HIGH_CONTRAST -> m.highContrast();
        };
    }

    /// Localized accent for theme selectors.
    static String accentLabel(Spectrum2Accent value, StudioMessages m) {
        return switch (value) {
            case BLUE -> m.accentBlue();
            case INDIGO -> m.accentIndigo();
            case PURPLE -> m.accentPurple();
            case MAGENTA -> m.accentMagenta();
            case RED -> m.accentRed();
            case ORANGE -> m.accentOrange();
            case GREEN -> m.accentGreen();
        };
    }

    /// Resolves the localized default typography specimen string.
    private String defaultTypeHeadline() {
        return messages().tyDefaultHeadline();
    }

    /// Publishes feedback to both the status bar and toast stack.
    void notifyUser(String message) {
        statusMessage.set(message);
        toasts.show(ToastRequest.info(message));
    }

    /// Builds the localized initial JSON document once at startup.
    private String initialDocument() {
        var m = messages();
        return """
                {
                  "name": "oruto-gallery",
                  "title": "%s",
                  "version": "1.0.0",
                  "runtime": {
                    "java": 25,
                    "targetVSyncHz": 60,
                    "steadyAllocBytes": 0,
                    "nativeReflection": false,
                    "configurationCache": true,
                    "fallbackBackend": null
                  },
                  "rendering": {
                    "backends": ["d3d11", "vulkan", "metal", "webgpu", "cpu"],
                    "opticalGlass": {
                      "ior": 1.52,
                      "blurPx": 1.2,
                      "refraction": 28.0,
                      "dispersion": 4.0,
                      "rimHighlight": 0.94,
                      "shadowOffsetY": -4
                    },
                    "colorSpace": "linear-sRGB",
                    "subpixelLcd": false
                  },
                  "typography": {
                    "shaper": "HarfRust",
                    "features": ["calt", "liga", "tnum"],
                    "writingModes": ["horizontal-tb", "vertical-lr", "rtl"],
                    "sampleEscape": "Line 1\\n\\t\\"Oruto UI\\" \\u2014 pure Java"
                  }
                }
                """.formatted(escapeJSON(m.edSampleTitle()));
    }

    /// Escapes a string value for embedding inside a JSON double-quoted literal.
    private static String escapeJSON(String value) {
        var out = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            switch (ch) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\b' -> out.append("\\b");
                case '\f' -> out.append("\\f");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (ch < 0x20) out.append(String.format(Locale.ROOT, "\\u%04x", (int) ch));
                    else out.append(ch);
                }
            }
        }
        return out.toString();
    }

    /// Resets the Controls & Forms workspace settings model to defaults.
    void resetSettingsForm() {
        projectName.set("Oruto Desktop App");
        projectNotes.set("");
        workers.set(8d);
        filter.set("");
        accessKey.set("");
        environment.set("prod");
        tier.set("standard");
        featTelemetry.set(true);
        featCaching.set(false);
        showNotice.set(true);
        showEdgeTag.set(true);
        liveSync.set(true);
        strictMode.set(false);
        alertThreshold.set(72f);
        budgetRange.set(DEFAULT_BUDGET);
        accentPreview.set(Color.argb8(0xff3b82f6));
        releaseDate.set(LocalDate.of(2026, 12, 25));
        sprintRange.set(new DateRange(LocalDate.of(2026, 12, 21), LocalDate.of(2026, 12, 27)));
        loadingPreview.set(false);
        notifyUser(messages().ctResetDone());
    }

    /// Lazily constructs and caches all 25,000 catalog items on first explorer visit.
    @Unmodifiable List<CatalogEntry> allEntries() {
        @Nullable var cached = catalogCache;
        if (cached != null) return cached;
        String[] folders = {
                "UI / Components", "UI / Controls", "UI / Layout",
                "Graphics / Shader IR", "Graphics / Sparse Strips",
                "Text / Fonts", "Text / Shaping",
                "Platform / Desktop Hosts", "Platform / Shared Textures"
        };
        String[] names = {
                "SignalGraph", "FlexMeasure", "FocusScope", "VirtualList",
                "GlyphAtlas", "StripRaster", "OpticalGlass", "TriangleMesh",
                "OpenTypePlan", "BidiResolver", "ColorSpaces", "SwapchainPool",
                "HitSnapshot", "ToastLayer", "TitlebarHit", "WebBridge"
        };
        String[] modules = {
                "oruto-core", "oruto-widgets", "oruto-scene", "oruto-shader",
                "oruto-render-gpu", "oruto-font", "oruto-text", "oruto-platform-win32"
        };
        String[] statuses = {"Stable", "Verified", "Fast-Path", "Zero-Alloc"};
        var list = new ArrayList<CatalogEntry>(CATALOG_SIZE);
        for (int i = 1; i <= CATALOG_SIZE; i++) {
            String folder = folders[(i * 7 + i / 17) % folders.length];
            String category = folder.substring(0, folder.indexOf(' '));
            String baseName = names[(i * 5 + i / 11) % names.length];
            String module = modules[(i * 3 + i / 19) % modules.length];
            int footprint = 4 + (i * 23) % 512;
            float latency = 0.04f + ((i * 13) % 180) / 100f;
            String status = statuses[(i * 11) % statuses.length];
            list.add(new CatalogEntry(i, baseName + " #" + i, module, category, folder, footprint, latency, status));
        }
        var frozen = List.copyOf(list);
        catalogCache = frozen;
        return frozen;
    }

    /// Computes the active catalog subset matching folder, star, and text search filters.
    private @Unmodifiable List<CatalogEntry> computeFiltered() {
        var all = allEntries();
        String folder = catalogFolder.get();
        String query = catalogSearch.get().trim().toLowerCase(Locale.ROOT);
        boolean onlyStarred = "Starred".equals(folder);
        @Unmodifiable Set<Integer> stars = onlyStarred ? starredIds.get() : Set.of();
        if ("All".equals(folder) && query.isEmpty()) return all;
        var out = new ArrayList<CatalogEntry>(Math.min(all.size(), 512));
        for (int i = 0; i < all.size(); i++) {
            var item = all.get(i);
            if (matchesCatalogFilter(item, folder, query, stars)) {
                out.add(item);
            }
        }
        return List.copyOf(out);
    }

    /// Tests whether one catalog entry satisfies the active folder, star, and search filters.
    boolean matchesCatalogFilter(CatalogEntry item) {
        String folder = catalogFolder.peek();
        String query = catalogSearch.peek().trim().toLowerCase(Locale.ROOT);
        @Unmodifiable Set<Integer> stars = "Starred".equals(folder) ? starredIds.peek() : Set.of();
        return matchesCatalogFilter(item, folder, query, stars);
    }

    /// Evaluates catalog membership against pre-normalized filter values.
    private static boolean matchesCatalogFilter(CatalogEntry item, String folder, String query,
                                                @Unmodifiable Set<Integer> stars) {
        if ("Starred".equals(folder)) {
            if (!stars.contains(item.id())) return false;
        } else if (!"All".equals(folder) && !item.category().equals(folder) && !item.folder().equals(folder)) {
            return false;
        }
        return query.isEmpty()
                || item.name().toLowerCase(Locale.ROOT).contains(query)
                || item.module().toLowerCase(Locale.ROOT).contains(query)
                || item.folder().toLowerCase(Locale.ROOT).contains(query)
                || item.status().toLowerCase(Locale.ROOT).contains(query);
    }

    /// Looks up a catalog entry by its one-based identifier.
    @Nullable CatalogEntry findEntry(int id) {
        var all = allEntries();
        return id >= 1 && id <= all.size() ? all.get(id - 1) : null;
    }

    /// Toggles the starred state of a catalog item.
    void toggleStar(int id) {
        var next = new LinkedHashSet<>(starredIds.peek());
        boolean added = next.add(id);
        if (!added) next.remove(id);
        starredIds.set(Set.copyOf(next));
        statusMessage.set(added ? messages().coStarredMsg(Integer.toString(id))
                : messages().coUnstarredMsg(Integer.toString(id)));
    }

    /// Appends deterministic telemetry events to the end-anchored stream list.
    void appendStreamEvents(int count) {
        String[] levels = {"INFO", "PERF", "GPU", "WARN"};
        String[] sources = {"commit", "layout", "render-gpu", "font-mgr", "input", "ipc"};
        String[] messages = {
                "Committed reactive batch with zero redundant layout passes",
                "Reused cached DisplayList across animated layer frame",
                "Updated sparse-strip tile bin buffer inside 16 KiB L1 budget",
                "Shaped grapheme fallback cluster via zero-copy mmap slice",
                "Synced snapped logical bounds with committed HitTestSnapshot",
                "Published immutable scene snapshot to active presentation queue"
        };
        var current = streamEvents.peek();
        var next = new ArrayList<StreamEvent>(current.size() + count);
        next.addAll(current);
        for (int i = 0; i < count; i++) {
            long seq = ++streamSeq;
            int totalSec = (int) (seq % 3600);
            String ts = String.format(Locale.ROOT, "%02d:%02d.%d", totalSec / 60, totalSec % 60, (int) ((seq * 3) % 10));
            String level = levels[(int) ((seq * 7) % levels.length)];
            String source = sources[(int) ((seq * 5) % sources.length)];
            String msg = messages[(int) ((seq * 3) % messages.length)] + " [#" + seq + "]";
            next.add(new StreamEvent(seq, ts, level, source, msg));
        }
        // Keep memory bounded while showcasing smooth scrolling over thousands of rows.
        int maxRows = 4000;
        if (next.size() > maxRows) {
            streamEvents.set(List.copyOf(next.subList(next.size() - maxRows, next.size())));
        } else {
            streamEvents.set(List.copyOf(next));
        }
    }

    /// Clears all buffered live stream events.
    void clearStream() {
        streamEvents.set(List.of());
    }

    /// Returns a localized display label for the active global UI font family.
    String uiFontDisplayLabel() {
        var m = messages();
        String family = uiFontFamily.get();
        return switch (family) {
            case "", "system-ui" -> m.fontSystemDefault();
            case "sans-serif" -> m.fontSans();
            case "serif" -> m.fontSerif();
            case "monospace" -> m.fontMono();
            default -> family;
        };
    }

    /// Returns a localized display label for the active typography specimen font family.
    String specimenFontDisplayLabel() {
        var m = messages();
        String family = specimenFontFamily.get();
        return switch (family) {
            case "" -> m.tySpecimenAuto();
            case "system-ui" -> m.fontSystemDefault();
            case "sans-serif" -> m.fontSans();
            case "serif" -> m.fontSerif();
            case "monospace" -> m.fontMono();
            default -> family;
        };
    }

    /// Returns a localized display label for the active code editor font family.
    String editorFontDisplayLabel() {
        var m = messages();
        String family = editorFontFamily.get();
        return switch (family) {
            case "", "monospace" -> m.fontMonoAuto();
            case "system-ui" -> m.fontSystemDefault();
            case "sans-serif" -> m.fontSans();
            case "serif" -> m.fontSerif();
            default -> family;
        };
    }

    /// Registers persistent application state with the DevTools hot-reload coordinator.
    void registerReloadState(ReloadableStateRegistry registry, EffectScope scope) {
        registry.register(scope, "page", page::peek, page::set);
        registry.register(scope, "designTab", designTab::peek, designTab::set);
        registry.register(scope, "dataTab", dataTab::peek, dataTab::set);
        registry.register(scope, "graphicsTab", graphicsTab::peek, graphicsTab::set);
        registry.register(scope, "platformTab", platformTab::peek, platformTab::set);
        registry.register(scope, "typeHeadline", typeHeadline::peek, typeHeadline::set);
        registry.register(scope, "catalogSearch", catalogSearch::peek, catalogSearch::set);
        registry.register(scope, "projectName", projectName::peek, projectName::set);
        registry.register(scope, "uiFontFamily", uiFontFamily::peek, uiFontFamily::set);
        registry.register(scope, "specimenFontFamily", specimenFontFamily::peek, specimenFontFamily::set);
        registry.register(scope, "editorFontFamily", editorFontFamily::peek, editorFontFamily::set);
        registry.register(scope, "m3Variant", () -> m3Variant.peek().name(),
                name -> m3Variant.set(Material3SchemeVariant.valueOf(name)));
        registry.register(scope, "m3Expressive", m3Expressive::peek, m3Expressive::set);
        registry.register(scope, "m3Contrast", m3Contrast::peek, m3Contrast::set);
    }

    /// Switches to a showcase room and selects its requested sub-tab atomically.
    void openRoomAndTab(int targetPage, int targetTab) {
        int clampedPage = Math.clamp(targetPage, 0, PAGE_COUNT - 1);
        page.set(clampedPage);
        switch (clampedPage) {
            case PAGE_DESIGN -> designTab.set(Math.clamp(targetTab, 0, 3));
            case PAGE_DATA -> dataTab.set(Math.clamp(targetTab, 0, 4));
            case PAGE_GRAPHICS -> graphicsTab.set(Math.clamp(targetTab, 0, 3));
            case PAGE_PLATFORM -> platformTab.set(Math.clamp(targetTab, 0, 3));
            case PAGE_CATALOG -> {
                var categories = WidgetCatalogRegistry.CatalogCategory.values();
                catalogCategory.set(categories[Math.clamp(targetTab, 0, categories.length - 1)].id());
                catalogCategoryExpanded.set(true);
                catalogSelectedId.set(null);
                catalogCompareMode.set(false);
            }
            default -> {}
        }
    }

    /// Returns the localized label for the supplied backend option.
    String backendLabel(BackendOption option) {
        return switch (option.id()) {
            case "cpu" -> messages().software();
            case "raster" -> messages().raster();
            default -> option.label();
        };
    }

    /// Updates the global UI font family across text widgets, controls, and menus.
    void selectUIFont(String family) {
        String normalized = family.isBlank() ? "system-ui" : family;
        if (normalized.equals(uiFontFamily.peek())) return;
        uiFontFamily.set(normalized);
        notifyUser(messages().fontUiSwitched(uiFontDisplayLabel()));
    }

    /// Native language names shared by the overview selector and command palette.
    static String languageLabel(Locale locale) {
        return switch (locale.getLanguage()) {
            case "zh" -> "简体中文";
            case "ja" -> "日本語";
            case "ar" -> "العربية";
            case "mn" -> "ᠮᠣᠩᠭᠣᠯ ᠪᠢᠴᠢᠭ";
            default -> "English";
        };
    }

    /// Uses the host's display language for automatic selection.
    void displayLocale(Supplier<Locale> source) {
        displayLocale = source;
        refreshLanguage();
    }

    /// Resolves the host language to one of the available translations.
    private Locale displayLanguage() {
        return StudioMessages.forLocale(displayLocale.get()).locale();
    }

    /// Selects a manual locale or restores automatic system matching when choice is null.
    void selectLanguage(@Nullable Locale choice) {
        automatic.set(choice == null);
        var next = choice == null ? displayLanguage() : StudioMessages.forLocale(choice).locale();
        if (next.equals(locale.peek())) return;
        boolean defaultHeadline = typeHeadline.peek().equals(defaultTypeHeadline());
        statusMessage.set("");
        lastControlEvent.set("");
        toasts.clear();
        locale.set(next);
        if (defaultHeadline) typeHeadline.set(defaultTypeHeadline());
    }

    /// Rechecks the JVM display language on window reactivation when in automatic mode.
    void refreshLanguage() {
        if (automatic.peek()) selectLanguage(null);
    }

    /// Returns whether the UI language automatically tracks the system display locale.
    boolean isAutomatic() {
        return automatic.get();
    }

    /// Reset is a single undoable edit.
    void resetMarkdownSample() {
        markdownDocument.replace(0, markdownDocument.snapshot().length(), DEFAULT_MARKDOWN);
    }

    private static final String DEFAULT_MARKDOWN = """
            # Oruto Hybrid Workbench
            Edit **Markdown** here. The `oruto://` preview lives in Java memory and talks back through a two-way JS bridge.

            ## Interactive Checklist
            - [x] Serve HTML from memory with zero open ports
            - [x] Sync light, dark and high-contrast themes
            - [ ] Check this in the preview, then press Ctrl+Z in the editor
            - [ ] Summon the lens and drag it from OSR onto the editor

            ## Composition Modes
            | Mode | Airspace | Rounded Clip & Glass |
            | --- | --- | --- |
            | Native Host | OS child window | Outside the viewport |
            | Offscreen OSR | Shared scene | Seamless |

            ```java
            controller.onMessage("md", this::onMessage);
            controller.postMessage("theme", "dark");
            ```

            > Native edits stream to WebView; WebView clicks write back to PieceTableDocument.

            ## Native Bridge Links
            - [Jump to Graphics & Motion](oruto://action/page/graphics)
            - [Jump to 25k Collections](oruto://action/page/collections)
            - [Trigger Native Toast](oruto://action/toast)
            """;
}
