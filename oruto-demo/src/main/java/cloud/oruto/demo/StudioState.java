package cloud.oruto.demo;
import cloud.oruto.widgets.ToastController;
import cloud.oruto.widgets.ToastRequest;

import cloud.oruto.base.reactive.IntSignal;
import cloud.oruto.base.reactive.ReadableSignal;
import cloud.oruto.base.reactive.Signal;
import cloud.oruto.core.control.RangeSlider;
import cloud.oruto.devtools.reload.ReloadableStateRegistry;
import cloud.oruto.widgets.CheckState;
import cloud.oruto.widgets.collection.SelectionMode;
import cloud.oruto.widgets.collection.SelectionModel;
import cloud.oruto.widgets.editor.PieceTableDocument;
import cloud.oruto.widgets.theme.Theme;
import cloud.oruto.widgets.theme.Themes;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Shared reactive model for Oruto Studio, surviving page switches, theme changes, and hot remounts.
@NotNullByDefault
final class StudioState {
    /// Primary clip editing workspace.
    static final int PAGE_STUDIO = 0;
    /// Control variants, menus, indicators, and motion gallery.
    static final int PAGE_CONTROLS = 1;
    /// Virtualized 5,000-item media catalogue.
    static final int PAGE_LIBRARY = 2;
    /// Piece-table cue editor and selectable session summary.
    static final int PAGE_NOTES = 3;
    /// Fluid triangle mesh, optical glass, vector canvas, and offscreen WebView lab.
    static final int PAGE_GRAPHICS = 4;
    /// Screen capture, floating pin, tray, shortcut, and live host services.
    static final int PAGE_DESKTOP = 5;
    /// Total number of studio navigation destinations.
    static final int PAGE_COUNT = 6;
    /// Resolved UI language, independent of user documents.
    final Signal<Locale> locale = Signal.of(displayLanguage());

    /// Restores the sample title in the active language.
    String defaultTitle() { return messages().wsNightTrain() + "  \uD83D\uDE03"; }

    /// Traditional Mongolian reads down columns progressing from left to right.
    boolean vertical() { return locale.peek().getScript().equals("Mong"); }

    /// Default selected interval in seconds.
    static final RangeSlider.Range DEFAULT_RANGE = new RangeSlider.Range(12, 45);
    /// Number of generated sample recordings in the virtualized library.
    static final int LIBRARY_SIZE = 5000;
    /// Localizes the initial document once. Language changes never edit the document.
    private String sampleNotes() {
        var m = messages();
        return "# " + m.wsNightTrain() + " — " + m.cueSheet() + "\n\n"
                + "00:00   [INTRO]    " + m.cueIntro() + "\n"
                + "00:12   [AMBIENCE] " + m.cueAmbient() + "\n"
                + "00:28   [LEAD]     " + m.cueLead() + "\n"
                + "00:45   [OUTRO]    " + m.cueOutro() + "\n"
                + "> " + m.cueTip() + "\n";
    }

    /// Immutable catalogue entry shared by the table, tree filter, and grid.
    @NotNullByDefault
    record ClipItem(int id, String title, String category, String folder, int durationSeconds,
                    int bpm, int sampleRateKhz, float peakDb, String tag) {}

    /// All generated recordings in stable ID order.
    final @Unmodifiable List<ClipItem> allClips = generateClips();
    /// Active visual theme shared by the shell and controls.
    final Signal<Theme> theme = Signal.of(Themes.light());
    /// Whether OS appearance changes override manual selection.
    boolean followSystem = true;
    /// Active navigation rail index.
    final Signal<Integer> page = Signal.of(PAGE_STUDIO);
    /// Editable clip caption shown on the waveform banner and inspector.
    final Signal<String> title = Signal.of(defaultTitle(), "clip.title");
    /// Selected clip interval in seconds.
    final Signal<RangeSlider.Range> range = Signal.of(DEFAULT_RANGE, "clip.range");
    /// Variable font weight endpoints for the banner kicker and heading.
    final Signal<RangeSlider.Range> weights = Signal.of(new RangeSlider.Range(300, 600), "clip.weights");
    /// Selected container format for export.
    final Signal<String> format = Signal.of("WAV");
    /// Selected mastering bit-depth preset.
    final Signal<String> quality = Signal.of("Studio 24-bit");
    /// Tri-state loudness normalization toggle.
    final Signal<CheckState> normalize = Signal.of(CheckState.INDETERMINATE);
    /// Output trim gain in decibels.
    final Signal<Float> gainDb = Signal.of(0f);
    /// Whether sharing creates a private link.
    final Signal<Boolean> privateLink = Signal.of(false);
    /// Optional password protecting the shared link.
    final Signal<String> sharePassword = Signal.of("");
    /// Playback state for the waveform ticker.
    final Signal<Boolean> playing = Signal.of(false);
    /// Current playhead timestamp in seconds.
    final Signal<Float> playhead = Signal.of(12f);
    /// Case-insensitive search query for the media library.
    final Signal<String> librarySearch = Signal.of("");
    /// Active folder or category filter from the tree or filter pills.
    final Signal<String> libraryFolder = Signal.of("All");
    /// Bookmarked clip identifiers surviving filter changes.
    final Signal<@Unmodifiable Set<Integer>> starredIds = Signal.of(Set.of(1, 4, 7, 12));
    /// Single-row selection shared across library actions and table.
    final SelectionModel<Object> tableSelection = new SelectionModel<>(SelectionMode.SINGLE);
    /// Multi-item marquee selection for the library grid.
    final SelectionModel<Object> gridSelection = new SelectionModel<>(SelectionMode.MULTIPLE);
    /// Tree node selection driving the folder filter.
    final SelectionModel<Object> treeSelection = new SelectionModel<>(SelectionMode.SINGLE);
    /// Derived filtered projection backing both the table and grid.
    final ReadableSignal<@Unmodifiable List<ClipItem>> filteredClips = Signal.computed(this::computeFiltered);
    /// Editable cue sheet document preserved across page switches.
    final PieceTableDocument notes = new PieceTableDocument(sampleNotes());
    /// Revision counter notifying document stat widgets when text changes.
    final IntSignal notesRevision = Signal.ofInt(0);
    /// Optical glass Gaussian blur radius in logical units.
    final Signal<Float> glassBlur = Signal.of(10f);
    /// Optical glass refraction offset in logical units.
    final Signal<Float> glassRefraction = Signal.of(16f);
    /// Optical glass chromatic dispersion strength.
    final Signal<Float> glassDispersion = Signal.of(2.5f);
    /// Whether the fluid triangle mesh animates continuously.
    final Signal<Boolean> meshAnimated = Signal.of(false);
    /// Latest contextual message displayed in the shell status bar.
    final Signal<String> statusMessage = Signal.of("");
    /// Live mirroring connection indicator shown in the header when enabled.
    final IntSignal viewers = Signal.ofInt(0);
    /// Remote viewers with input access.
    final IntSignal controllers = Signal.ofInt(0);
    /// Effective selection, including device-loss and browser negotiation changes.
    final Signal<String> backendId = Signal.of("cpu");

    /// Whether the header reserves space for the remote mirror indicator.
    boolean mirroring;
    /// Whether the grid was the most recently selected library view.
    boolean lastSelectionGrid;

    /// Initializes cross-widget reactive bindings that do not require a mounted tree.
    StudioState() {
        notes.onChange(notesRevision::inc);
        treeSelection.selectSingle("All");
        tableSelection.selectSingle(1);
    }

    /// Generates a deterministic 5,000-item studio catalogue across four categories.
    private static @Unmodifiable List<ClipItem> generateClips() {
        String[] folders = {
                "Field / Urban", "Field / Nature", "Field / Transit",
                "Studio / Vocals", "Studio / Foley",
                "Live / Concert", "Live / Rehearsal",
                "Synth / Pads", "Synth / Pulses"
        };
        String[] subjects = {
                "Night train", "Rain skylight", "Subway doors", "Harbor foghorn",
                "Warm tape pad", "Dry snare room", "Glass chimes", "Footsteps snow",
                "Late quartet", "Analogue pulse", "Bridge wind", "Choir swell"
        };
        String[] tags = {"Master", "Clean", "Raw", "Stereo", "Binaural", "Loop"};
        int[] rates = {48, 96, 44, 48};
        var list = new ArrayList<ClipItem>(LIBRARY_SIZE);
        for (int i = 1; i <= LIBRARY_SIZE; i++) {
            String folder = folders[(i * 7 + i / 13) % folders.length];
            String category = folder.substring(0, folder.indexOf(' '));
            String subject = subjects[(i * 5 + i / 7) % subjects.length];
            int duration = 8 + (i * 11) % 53;
            int bpm = 68 + (i * 13) % 92;
            int rate = rates[i % rates.length];
            float peak = -0.3f - ((i * 17) % 140) / 10f;
            String tag = tags[(i * 3) % tags.length];
            list.add(new ClipItem(i, subject + " #" + i, category, folder, duration, bpm, rate, peak, tag));
        }
        return List.copyOf(list);
    }

    /// Computes the active catalogue subset from folder, star, and text filters.
    private @Unmodifiable List<ClipItem> computeFiltered() {
        String folder = libraryFolder.get();
        String query = librarySearch.get().trim().toLowerCase(Locale.ROOT);
        @Unmodifiable Set<Integer> stars = starredIds.get();
        boolean onlyStarred = "Starred".equals(folder);
        if ("All".equals(folder) && query.isEmpty()) return allClips;
        var m = messages();
        var out = new ArrayList<ClipItem>(Math.min(allClips.size(), 512));
        for (int i = 0; i < allClips.size(); i++) {
            var item = allClips.get(i);
            if (onlyStarred) {
                if (!stars.contains(item.id())) continue;
            } else if (!"All".equals(folder) && !item.category().equals(folder) && !item.folder().equals(folder)) {
                continue;
            }
            if (!query.isEmpty()
                    && !item.title().toLowerCase(Locale.ROOT).contains(query)
                    && !LibraryPage.clipTitle(item, m).toLowerCase(Locale.ROOT).contains(query)
                    && !LibraryPage.folderLabel(item.folder(), m).toLowerCase(Locale.ROOT).contains(query)
                    && !item.folder().toLowerCase(Locale.ROOT).contains(query)
                    && !item.tag().toLowerCase(Locale.ROOT).contains(query)) {
                continue;
            }
            out.add(item);
        }
        return List.copyOf(out);
    }

    /// Looks up a clip by its one-based identifier, or returns null when out of range.
    @Nullable ClipItem findClip(int id) {
        return id >= 1 && id <= allClips.size() ? allClips.get(id - 1) : null;
    }

    /// Loads a library clip into the primary Clip Studio workspace and navigates to it.
    void loadClip(ClipItem item) {
        playing.set(false);
        title.set(LibraryPage.clipTitle(item, messages()));
        int end = Math.clamp(item.durationSeconds(), 6, 60);
        range.set(new RangeSlider.Range(0, end));
        playhead.set(0f);
        format.set(item.sampleRateKhz() >= 96 ? "FLAC" : "WAV");
        statusMessage.set(messages().loaded(title.peek(), LibraryPage.folderLabel(item.folder(), messages())));
        page.set(PAGE_STUDIO);
    }

    /// Toggles the starred state for the given clip ID.
    void toggleStar(int id) {
        var next = new LinkedHashSet<>(starredIds.peek());
        boolean added = next.add(id);
        if (!added) next.remove(id);
        starredIds.set(Set.copyOf(next));
        statusMessage.set(added ? messages().starred(Integer.toString(id)) : messages().unstarred(Integer.toString(id)));
    }

    /// Restores the primary clip title, range, and playhead to their defaults.
    void resetClip() {
        playing.set(false);
        title.set(defaultTitle());
        range.set(DEFAULT_RANGE);
        playhead.set((float) DEFAULT_RANGE.lower());
        notifyUser(messages().restored());
    }

    /// Appends a timestamped cue line for the active selection into the notes document.
    void insertCueInNotes() {
        var r = range.peek();
        String cue = "\n" + formatTime((int) Math.round(r.lower())) + "   [CUE]      "
                + (title.peek().isBlank() ? messages().wsUntitled() : title.peek())
                + "  (" + formatTime((int) Math.round(r.upper())) + ")";
        int len = notes.snapshot().length();
        notes.insert(len, cue);
        statusMessage.set(messages().cueInserted(formatTime((int) Math.round(r.lower()))));
    }

    /// Registers persistent application state with the DevTools hot-reload coordinator.
    void registerReloadState(ReloadableStateRegistry registry, cloud.oruto.base.reactive.EffectScope scope) {
        registry.register(scope, "title", title::peek, title::set);
        registry.register(scope, "range", range::peek, range::set);
        registry.register(scope, "page", page::peek, page::set);
        registry.register(scope, "librarySearch", librarySearch::peek, librarySearch::set);
    }

    /// Formats the active range as a human-readable start and end timestamp pair.
    String rangeLabel() {
        var r = range.get();
        return formatTime((int) Math.round(r.lower())) + " - " + formatTime((int) Math.round(r.upper()));
    }

    /// Formats whole seconds within a one-minute clip as MM:SS.
    static String formatTime(int seconds) {
        int clamped = Math.max(0, seconds);
        int m = clamped / 60;
        int s = clamped % 60;
        return (m < 10 ? "0" : "") + m + (s < 10 ? ":0" : ":") + s;
    }

    /// Requests a full presentation refresh after a text raster policy change.
    Runnable refreshText = () -> {};
    final cloud.oruto.base.reactive.BooleanSignal lcd = Signal.ofBoolean(false);
    final cloud.oruto.base.reactive.BooleanSignal hinting = Signal.ofBoolean(false);

    /// Studio-wide notification queue.
    final ToastController toasts = new ToastController();
    /// Publishes feedback in both the status strip and the notification stack.
    void notifyUser(String message) {
        statusMessage.set(message);
        toasts.show(ToastRequest.info(message));
    }


    /// Manual choices survive activation until the user selects Automatic.
    private boolean automatic = true;

    /// Uses the display locale rather than regional number and date preferences.
    private static Locale displayLanguage() {
        return StudioMessages.forLocale(Locale.getDefault(Locale.Category.DISPLAY)).locale();
    }

    /// A null choice restores automatic language selection immediately.
    void selectLanguage(@Nullable Locale choice) {
        automatic = choice == null;
        var next = choice == null ? displayLanguage() : StudioMessages.forLocale(choice).locale();
        if (next.equals(locale.peek())) return;
        boolean sample = title.peek().equals(defaultTitle());
        statusMessage.set("");
        toasts.clear();
        locale.set(next);
        if (sample) title.set(defaultTitle());
    }

    /// Rechecks the JVM display language on window activation without an idle timer.
    void refreshLanguage() {
        if (automatic) selectLanguage(null);
    }

    /// Subscribes the calling binding to language changes.
    StudioMessages messages() { return StudioMessages.forLocale(locale.get()); }

}
