package cloud.oruto.demo;
import cloud.oruto.widgets.Tooltip;
import cloud.oruto.widgets.SplitPane;
import cloud.oruto.widgets.Disclosure;
import cloud.oruto.widgets.SplitPaneItem;
import cloud.oruto.widgets.SplitOrientation;

import cloud.oruto.core.environment.Environment;
import cloud.oruto.core.component.EnvironmentProvider;
import cloud.oruto.text.Hyphens;
import cloud.oruto.text.WritingMode;

import cloud.oruto.core.widgets.RichTextWidget;
import cloud.oruto.core.widgets.TextSpan;
import cloud.oruto.text.FontFeature;
import cloud.oruto.text.FontSlant;
import cloud.oruto.font.TableTag;
import cloud.oruto.scene.DisplayList;
import cloud.oruto.text.TextDecoration;
import cloud.oruto.text.TextOverflow;
import cloud.oruto.base.color.Color;
import cloud.oruto.base.geometry.Point;
import cloud.oruto.base.geometry.Rect;
import cloud.oruto.base.geometry.RoundedRect;
import cloud.oruto.base.geometry.Size;
import cloud.oruto.base.reactive.Signal;
import cloud.oruto.core.DirtyDomain;
import cloud.oruto.core.FrameTicker;
import cloud.oruto.core.animation.Easing;
import cloud.oruto.core.component.Widget;
import cloud.oruto.core.control.RangeSlider;
import cloud.oruto.core.control.TextInput;
import cloud.oruto.core.input.EventPhase;
import cloud.oruto.core.input.PointerAction;
import cloud.oruto.core.input.PointerEvent;
import cloud.oruto.core.input.RoutedEventContext;
import cloud.oruto.core.layout.BoxConstraints;
import cloud.oruto.core.layout.LayoutContext;
import cloud.oruto.core.layout.LayoutMetrics;
import cloud.oruto.core.scene.OverlayPainter;
import cloud.oruto.core.style.StyleBuilder;
import cloud.oruto.core.style.StyleKey;
import cloud.oruto.core.style.StyleSheet;
import cloud.oruto.core.style.TweenTransition;
import cloud.oruto.core.widgets.Box;
import cloud.oruto.core.widgets.Column;
import cloud.oruto.core.widgets.CrossAxisAlignment;
import cloud.oruto.core.widgets.FlexItem;
import cloud.oruto.core.widgets.MainAxisAlignment;
import cloud.oruto.core.widgets.Row;
import cloud.oruto.core.widgets.TextWidget;
import cloud.oruto.scene.Brush;
import cloud.oruto.scene.Canvas;
import cloud.oruto.scene.Gradient;
import cloud.oruto.scene.Path;
import cloud.oruto.spi.ime.ImeInputMode;
import cloud.oruto.spi.surface.CursorShape;
import cloud.oruto.text.TextAlign;
import cloud.oruto.widgets.ActionButton;
import cloud.oruto.widgets.Checkbox;
import cloud.oruto.widgets.ComboBox;
import cloud.oruto.widgets.ContextMenu;
import cloud.oruto.widgets.MenuItem;
import cloud.oruto.widgets.ProgressBar;
import cloud.oruto.widgets.RadioGroup;
import cloud.oruto.widgets.RadioOption;
import cloud.oruto.widgets.Spinner;
import cloud.oruto.widgets.TabItem;
import cloud.oruto.widgets.Tabs;
import cloud.oruto.widgets.ToggleSwitch;
import cloud.oruto.widgets.icon.StandardIcon;
import cloud.oruto.widgets.theme.ControlSize;
import cloud.oruto.widgets.theme.ControlStyle;
import cloud.oruto.widgets.theme.ControlVariant;
import cloud.oruto.widgets.theme.Theme;
import java.util.List;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNullByDefault;

/// Primary Clip Studio workspace with interactive waveform scrubbing, inspector, and export controls.
@NotNullByDefault
final class StudioWorkspacePage {
    /// Utility container only.
    private StudioWorkspacePage() {}

    /// Builds the Clip Studio page with responsive hero banner, transport bar, and two-column inspector.
    static Widget build(StudioState state, Runnable openResetDialog, Runnable openExportDialog,
                        Consumer<Widget> openDetailsPopup) {
        var detailsButton = ActionButton.of("Details", () -> {})
                .variant(ControlVariant.SECONDARY)
                .controlStyle(ControlStyle.OUTLINE)
                .leadingIcon(StandardIcon.INFO);
        detailsButton.onClick(() -> openDetailsPopup.accept(detailsButton));

        var waveform = new WaveformCanvas(state);
        var waveformWithMenu = new ContextMenu(waveform, List.of(
                new MenuItem("Play / Pause", "Space", false, () -> togglePlayback(state)),
                new MenuItem("Select All", "", false, () -> selectAll(state)),
                new MenuItem("Reset Range", "", false, state::resetClip),
                MenuItem.separator(),
                new MenuItem("Selection Details...", "", false, () -> openDetailsPopup.accept(detailsButton)),
                new MenuItem("Insert Cue in Notes", "", false, state::insertCueInNotes)));

        var hero = heroBanner(state, waveformWithMenu);
        var transport = transportStrip(state, detailsButton, openResetDialog, openExportDialog);
        var inspector = SplitPane.of(SplitOrientation.HORIZONTAL, List.of(
                SplitPaneItem.of(Disclosure.of("Clip Inspector",
                        clipInspectorCard(state, detailsButton, openDetailsPopup)).initiallyExpanded(true)).minExtent(240),
                SplitPaneItem.of(Disclosure.of("Output Inspector",
                        outputInspectorCard(state)).initiallyExpanded(true)).minExtent(240)));

        return Column.create().gap(16).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(hero, transport, inspector, typography(state));
    }

    /// Previews weight, truncation, inline styles and OpenType feature switches.
    private static Widget typography(StudioState state) {
        var title = TextWidget.bind(state.title::get).fontFamily("Segoe UI Variable", "Inter Variable", "system-ui").italic()
                .overflow(TextOverflow.ELLIPSIS).maxLines(1);
        title.style(s -> s.fontSize(20).bind(StyleKey.FONT_WEIGHT, () -> (float) state.weights.get().upper()));
        var bold = TextWidget.of("Night train  \u591c\u73ed\u5217\u8f66").fontFamily("Arial", "sans-serif");
        bold.style(s -> s.fontWeight(700).fontSize(17));
        var symbols = TextWidget.of("\ud83d\ude00   \ud83d\ude80   \u2705      \u00a9   \u2122      \u2764\ufe0e   \u2764\ufe0f");
        symbols.style(s -> s.fontSize(19));
        var single = TextWidget.of("Take 04   /   Platform ambience, distant footsteps and an overnight train arriving in the rain")
                .maxLines(1).overflow(TextOverflow.ELLIPSIS);
        var caption = TextWidget.of("A station after midnight. Rain taps the glass as the last train pulls away. "
                + "The announcements fade and a low, steady rhythm returns to the empty platform.")
                .maxLines(2).overflow(TextOverflow.ELLIPSIS);
        var marks = Row.create().gap(18).children(
                TextWidget.of("Transcript").decoration(TextDecoration.UNDERLINE),
                TextWidget.of("Outtake").decoration(TextDecoration.STRIKETHROUGH),
                TextWidget.of("Review").decoration(TextDecoration.WAVY_UNDERLINE.withColor(Color.argb8(0xffd94b43))));
        var calt = Signal.ofBoolean(true);
        var liga = Signal.ofBoolean(true);
        var tnum = Signal.ofBoolean(false);
        var switches = Row.create().gap(16).children(
                ToggleSwitch.controlled("calt", calt, calt::set),
                ToggleSwitch.controlled("liga", liga, liga::set),
                ToggleSwitch.controlled("tnum", tnum, tnum::set));
        var preview = RichTextWidget.bind(() -> List.of(
                TextSpan.builder("A night in transit   ").fontSize(22).fontWeight(700).build(),
                TextSpan.builder("Take 04").fontSlant(FontSlant.ITALIC).fontSize(13)
                        .background(Color.argb8(0xffdceafe)).foreground(Color.argb8(0xff14345a))
                        .onClick(() -> state.statusMessage.set("Take 04 selected")).build(),
                TextSpan.of("   \ud83d\udc68\u200d\ud83d\udc69\u200d\ud83d\udc67\u200d\ud83d\udc66   \ud83d\udc4d\ud83c\udffd   1\ufe0f\u20e3\n"),
                TextSpan.builder("a -> b  =>  !==  <=  >=    0123456789    office\n")
                        .fontFamily("Cascadia Code", "JetBrains Mono", "Fira Code", "monospace")
                        .fontFeatures(feature("calt", calt.get()), feature("liga", liga.get()), feature("tnum", tnum.get())).build(),
                TextSpan.builder("Sphinx of black quartz, judge my vow \u2014 gjpqy").decoration(TextDecoration.UNDERLINE).build(),
                TextSpan.of("   The station lights drift across the glass as the night train crosses the river. "
                        + "A quiet rhythm carries us through the sleeping city."))).textAlign(TextAlign.JUSTIFY);
        var faces = Column.create().gap(8).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(title, bold, symbols);
        var captions = Column.create().gap(10).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(single, caption, marks);
        return StudioComponents.card(Column.create().gap(12).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                StudioComponents.sectionHeader("Typography & Rich Text", "Adjust the upper weight to preview the clip title", null),
                Row.create().gap(24).crossAxisAlignment(CrossAxisAlignment.START)
                        .children(FlexItem.grow(1).applyTo(faces), FlexItem.grow(1).applyTo(captions)),
                switches, preview,
                Row.create().gap(16).children(
                        new EnvironmentProvider(Environment.empty().with(Environment.WRITING_MODE, WritingMode.VERTICAL_RL),
                                RichTextWidget.of(TextSpan.builder("2026").combineUpright(true).build(), TextSpan.of("\u5e74"),
                                        TextSpan.builder("12").combineUpright(true).build(), TextSpan.of("\u6708"))
                                        .fixedSize(32, 88)),
                        Column.create().gap(8).children(
                                RichTextWidget.of(TextSpan.ruby("\u6f22\u5b57", "\u304b\u3093\u3058"),
                                        TextSpan.of("   International typography")),
                                TextWidget.of("Soft hy\u00adphens and automatic hyphenation in internationalization.")
                                        .hyphens(Hyphens.AUTO).fixedSize(220, 64))),
                Row.create().gap(16).children(
                        ToggleSwitch.controlled("Vertical hinting", state.hinting, value -> {
                            state.hinting.set(value);
                            state.refreshText.run();
                        }),
                        ToggleSwitch.controlled("RGB LCD (1x)", state.lcd, value -> {
                            state.lcd.set(value);
                            state.refreshText.run();
                        }))));
    }

    /// Materializes a feature switch for the live paragraph.
    private static FontFeature feature(String tag, boolean enabled) {
        return new FontFeature(TableTag.of(tag), enabled ? 1 : 0);
    }

    /// Toggles waveform playback and updates the status line.
    private static void togglePlayback(StudioState state) {
        boolean next = !state.playing.peek();
        state.playing.set(next);
        if (next) {
            var r = state.range.peek();
            float head = state.playhead.peek();
            if (head < r.lower() || head >= r.upper()) state.playhead.set((float) r.lower());
        }
        state.statusMessage.set(next ? "Playing selection..." : "Playback paused");
    }

    /// Expands the clip selection to the full 60-second timeline.
    private static void selectAll(StudioState state) {
        state.range.set(new RangeSlider.Range(0, 60));
        state.statusMessage.set("Selected full 01:00 clip");
    }

    /// Builds the OKLab gradient waveform banner whose heading reacts to variable font weight sliders.
    private static Widget heroBanner(StudioState state, Widget waveform) {
        var kicker = TextWidget.bind(() -> "ORUTO  /  " + state.messages().studio().toUpperCase(state.locale.get())).maxLines(1);
        kicker.style(s -> s.fontSize(11f).foreground(Color.argb8(0xffb9dafe))
                .bind(StyleKey.FONT_WEIGHT, () -> (float) state.weights.get().lower()));

        var formatChip = heroChip(state.format::get);
        var playChip = heroChip(() -> state.playing.get() ? state.messages().playing() : state.messages().paused() + "  ·  "
                + StudioState.formatTime((int) Math.floor(state.playhead.get())));
        var topRow = Row.create().gap(10).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(FlexItem.grow(1).applyTo(kicker), formatChip, playChip);

        var heading = TextWidget.bind(() -> state.title.get().isBlank() ? "Untitled clip" : state.title.get())
                .maxLines(1)
                .style(s -> s.fontSize(28f).foreground(Color.WHITE)
                        .bind(StyleKey.FONT_WEIGHT, () -> (float) state.weights.get().upper())
                        .transition(StyleKey.FONT_WEIGHT, new TweenTransition(120_000_000L, Easing.LINEAR)));

        var hint = TextWidget.of("Click or drag waveform to scrub  ·  Right-click for clip actions").maxLines(1)
                .style(s -> s.fontSize(11.5f).foreground(Color.argb8(0xb8dbe6ff)));

        var progress = ProgressBar.controlled(Signal.computedFloat(() -> {
            var r = state.range.get();
            double span = Math.max(1e-3, r.upper() - r.lower());
            return (float) Math.clamp((state.playhead.get() - r.lower()) / span, 0d, 1d);
        })).fixedSize(120, 6);
        var bottomRow = Row.create().gap(12).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(FlexItem.grow(1).applyTo(hint), progress);

        var body = Column.create().gap(10).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(topRow, heading, waveform, bottomRow);

        return Box.create().clipContent(true)
                .style(s -> s.bg(Gradient.linearOklab(0, 0, 760, 210,
                                Color.argb8(0xff111c3d), Color.argb8(0xff4b389e)))
                        .rounded(16).paddingInline(24).paddingBlock(20))
                .child(body);
    }

    /// Creates a translucent pill badge tailored for the dark hero gradient surface.
    private static Widget heroChip(java.util.function.Supplier<String> text) {
        return Box.create()
                .style(s -> s.bg(Brush.solid(Color.argb8(0x2effffff)))
                        .borderWidth(1).borderColor(Color.argb8(0x38ffffff))
                        .rounded(999).paddingInline(10).paddingBlock(3))
                .child(TextWidget.bind(text).maxLines(1)
                        .style(s -> s.fontSize(11f).fontWeight(600).foreground(Color.WHITE)));
    }

    /// Builds the transport buttons, live playback bar, and export dialog triggers.
    private static Widget transportStrip(StudioState state, ActionButton detailsButton,
                                         Runnable openResetDialog, Runnable openExportDialog) {
        var playBtn = ActionButton.of("Play / Pause", () -> togglePlayback(state))
                .bindLabel(() -> state.messages().transport())
                .size(ControlSize.S)
                .variant(ControlVariant.ACCENT)
                .controlStyle(ControlStyle.FILL);
        playBtn.testTag("clip.playback");
        var selectAllBtn = ActionButton.of("Select all", () -> selectAll(state))
                .bindLabel(() -> state.messages().selectAll())
                .size(ControlSize.S)
                .variant(ControlVariant.PRIMARY)
                .controlStyle(ControlStyle.OUTLINE);
        var resetBtn = ActionButton.of("Reset", openResetDialog)
                .bindLabel(() -> state.messages().reset())
                .size(ControlSize.S)
                .variant(ControlVariant.NEGATIVE)
                .controlStyle(ControlStyle.QUIET);
        var exportBtn = ActionButton.of("Export Clip", openExportDialog)
                .bindLabel(() -> state.messages().exportClip())
                .size(ControlSize.S)
                .variant(ControlVariant.ACCENT)
                .controlStyle(ControlStyle.FILL)
                .leadingIcon(StandardIcon.CHECK);

        var duration = TextWidget.bind(() -> {
            var r = state.range.get();
            return (int) Math.round(r.upper() - r.lower()) + "s";
        }).maxLines(1);
        duration.style(s -> s.fontSize(12.5f).fontWeight(600)
                .bind(StyleKey.FOREGROUND, () -> Theme.from(duration.environment()).palette().textSecondary()));

        var left = Row.create().gap(6).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(Tooltip.of(playBtn, "Play or pause selection").shortcut("Space"), selectAllBtn,
                        Tooltip.of(resetBtn, "Restore clip defaults"), detailsButton.size(ControlSize.S));
        var right = Row.create().gap(10).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(duration, Tooltip.of(exportBtn, "Review export settings").shortcut("Enter"));

        return StudioComponents.card(
                Row.create().gap(10).crossAxisAlignment(CrossAxisAlignment.CENTER)
                        .children(FlexItem.grow(1).applyTo(left), right));
    }

    /// Builds the left inspector card for clip title, range selection, and variable weight tuning.
    private static Widget clipInspectorCard(StudioState state, ActionButton detailsButton,
                                            Consumer<Widget> openDetailsPopup) {
        var input = StudioComponents.styledInput(TextInput.controlled(state.title, state.title::set)
                .inputMode(ImeInputMode.SEARCH).autocorrect(false)
                .onSubmit(() -> openDetailsPopup.accept(detailsButton)));
        input.testTag("clip.title");

        var presets = Row.create().gap(6).children(
                presetButton("Night", () -> state.title.set(StudioState.DEFAULT_TITLE)),
                presetButton("Rain", () -> state.title.set("Rain skylight  \u96e8\u5929")),
                presetButton("Subway", () -> state.title.set("Tokyo subway  \u6771\u4eac")));

        var rangeReadout = TextWidget.bind(state::rangeLabel).textAlign(TextAlign.END).maxLines(1);
        rangeReadout.style(s -> s.fontSize(13f).fontWeight(600)
                .bind(StyleKey.FOREGROUND, () -> Theme.from(rangeReadout.environment()).palette().accent()));
        var cleanRangeHeader = Row.create().gap(12).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                FlexItem.grow(1).applyTo(fieldLabel("Selected interval")), rangeReadout);

        var weightReadout = TextWidget.bind(() -> (int) state.weights.get().lower() + " / " + (int) state.weights.get().upper())
                .maxLines(1);
        weightReadout.style(s -> s.fontSize(13f).fontWeight(600)
                .bind(StyleKey.FOREGROUND, () -> Theme.from(weightReadout.environment()).palette().textSecondary()));
        var weightHeader = Row.create().gap(12).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                FlexItem.grow(1).applyTo(fieldLabel("Variable font weight")), weightReadout);

        var rangeSlider = RangeSlider.controlled(0, 60, 1, state.range, r -> {
            state.range.set(r);
            float head = state.playhead.peek();
            if (head < r.lower() || head > r.upper()) state.playhead.set((float) r.lower());
        });
        rangeSlider.style(s -> s
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(rangeSlider.environment()).palette().surfaceActive()))
                .bind(StyleKey.BORDER_COLOR, () -> Theme.from(rangeSlider.environment()).palette().accent())
                .bind(StyleKey.FOREGROUND, () -> Theme.from(rangeSlider.environment()).palette().focusRing()));
        var weightSlider = RangeSlider.controlled(100, 900, 1, state.weights, state.weights::set);
        weightSlider.style(s -> s
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(weightSlider.environment()).palette().surfaceActive()))
                .bind(StyleKey.BORDER_COLOR, () -> Theme.from(weightSlider.environment()).palette().accent())
                .bind(StyleKey.FOREGROUND, () -> Theme.from(weightSlider.environment()).palette().focusRing()));

        var content = Column.create().gap(12).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                StudioComponents.sectionHeader("Clip Metadata", "Live text, CJK/Emoji shaping, and timeline bounds", null),
                fieldLabel("Clip name"),
                input,
                presets,
                StudioComponents.divider(false),
                cleanRangeHeader,
                rangeSlider,
                weightHeader,
                weightSlider);
        return StudioComponents.card(content);
    }

    /// Creates a compact preset chip button.
    private static ActionButton presetButton(String label, Runnable action) {
        return ActionButton.of(label, action)
                .size(ControlSize.S)
                .variant(ControlVariant.SECONDARY)
                .controlStyle(ControlStyle.OUTLINE);
    }

    /// Builds the right inspector card hosting Output and Sharing tabs.
    private static Widget outputInspectorCard(StudioState state) {
        var tabs = Tabs.of(List.of(
                TabItem.of(0, "Output", () -> Column.create().gap(12).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(
                                Row.create().gap(12).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                                        FlexItem.grow(1).applyTo(fieldLabel("Container format")),
                                        ComboBox.controlled(List.of("WAV", "FLAC", "MP3", "Opus"),
                                                v -> v, state.format, state.format::set)),
                                fieldLabel("Mastering quality"),
                                RadioGroup.controlled(List.of(
                                        new RadioOption<>("Studio 24-bit", "24-bit", false),
                                        new RadioOption<>("Standard 16-bit", "16-bit", false),
                                        new RadioOption<>("Draft", "Draft", false)),
                                        state.quality, state.quality::set),
                                Checkbox.controlled("Normalize loudness (-14 LUFS)",
                                        state.normalize, state.normalize::set),
                                StudioComponents.sliderRow("Output trim gain", state.gainDb, -12f, 6f, 0.5f,
                                        v -> state.messages().gain(v)))
                        .style(s -> s.paddingBlock(10))),
                TabItem.of(1, "Sharing", () -> {
                    var password = StudioComponents.styledInput(TextInput.controlled(state.sharePassword, state.sharePassword::set)
                            .passwordMode(true));
                    var readiness = ProgressBar.controlled(Signal.computedFloat(() -> {
                        if (!state.privateLink.get()) return 0.25f;
                        int len = state.sharePassword.get().length();
                        return Math.min(1f, 0.4f + len * 0.08f);
                    }));
                    return Column.create().gap(12).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                            ToggleSwitch.of("Enable private link", state.privateLink.peek())
                                    .onChange(state.privateLink::set),
                            fieldLabel("Access password"),
                            password,
                            Row.create().gap(10).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                                    FlexItem.grow(1).applyTo(readiness),
                                    Spinner.create().fixedSize(22, 22)),
                            TextWidget.bind(() -> state.privateLink.get()
                                    ? (state.sharePassword.get().length() >= 8
                                    ? "Link ready for encrypted sharing" : "Add an 8+ character password")
                                    : "Public studio preview link disabled").maxLines(2).style(s -> s.fontSize(12f)))
                            .style(s -> s.paddingBlock(10));
                })), 0);

        return StudioComponents.card(Column.create().gap(12).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                StudioComponents.sectionHeader("Export & Sharing", "Container format, loudness, and link security",
                        StudioComponents.badge(state.format::get, StudioComponents.BadgeTone.ACCENT)),
                tabs));
    }

    /// Creates a consistent secondary field label inside inspector cards.
    private static Widget fieldLabel(String text) {
        var label = TextWidget.of(text).maxLines(1);
        label.style(s -> s.fontSize(12.5f).fontWeight(600)
                .bind(StyleKey.FOREGROUND, () -> Theme.from(label.environment()).palette().textSecondary()));
        return label;
    }

    /// Interactive 72-bar waveform canvas with selection range overlay and animated playhead scrubbing.
    @NotNullByDefault
    private static final class WaveformCanvas extends Widget implements OverlayPainter, FrameTicker {
        /// Horizontal resize cursor signalling timeline scrubbing.
        private static final StyleSheet DEFAULT_STYLE = new StyleBuilder().cursor(CursorShape.RESIZE_EW).build();
        /// Precomputed deterministic bar amplitudes.
        private static final float[] SAMPLES = buildSamples();
        /// Selected samples inside the active interval.
        private static final Brush SELECTED = Brush.solid(Color.argb8(0xff8effe0));
        /// Unselected samples outside the interval.
        private static final Brush DIMMED = Brush.solid(Color.argb8(0x52ffffff));
        /// Highlight tint covering the selected region.
        private static final Brush BAND = Brush.solid(Color.argb8(0x1fffffff));
        /// Crisp playhead indicator ink.
        private static final Brush PLAYHEAD = Brush.solid(Color.argb8(0xffffdf6b));
        /// Shared studio model.
        private final StudioState state;
        /// Active scrubbing pointer ID, or -1 when idle.
        private int dragPointer = -1;
        /// Last frame timestamp used for delta playback advancement.
        private long lastNanos;

        /// Attaches pointer scrubbing handlers.
        WaveformCanvas(StudioState state) {
            this.state = state;
            focusable(false);
            onPointer(EventPhase.AT_TARGET, this::handlePointer);
        }

        /// Supplies timeline cursor feedback.
        @Override protected StyleSheet defaultStyle() { return DEFAULT_STYLE; }

        /// Computes normalized synthetic waveform peaks.
        private static float[] buildSamples() {
            float[] values = new float[72];
            for (int i = 0; i < values.length; i++) {
                double wave = Math.abs(Math.sin(i * 0.29) * Math.cos(i * 0.71));
                double pulse = 0.25 + 0.75 * Math.abs(Math.sin(i * 0.11 + 0.4));
                values[i] = (float) Math.clamp(0.14 + wave * pulse * 0.86, 0.14, 1.0);
            }
            return values;
        }

        /// Registers the playback ticker and reactive paint bindings while mounted.
        @Override protected void onMount() {
            super.onMount();
            runtime().addTicker(mountScope(), this);
            watchPaint(() -> {
                state.range.get();
                state.playhead.get();
                if (!state.playing.get()) lastNanos = 0;
            });
        }

        /// Clears playback timing and active drag state on unmount.
        @Override protected void onUnmount() {
            lastNanos = 0;
            dragPointer = -1;
            super.onUnmount();
        }

        /// Active only while playback is toggled on.
        @Override public boolean isActive() {
            return state.playing.peek();
        }

        /// Advances the playhead smoothly inside the selected range.
        @Override public void tick(long nanos) {
            if (!state.playing.peek()) {
                lastNanos = 0;
                return;
            }
            if (lastNanos == 0) {
                lastNanos = nanos;
                return;
            }
            double dt = Math.clamp((nanos - lastNanos) * 1e-9, 0d, 0.25d);
            lastNanos = nanos;
            var r = state.range.peek();
            double next = state.playhead.peek() + dt * 4.0;
            if (next > r.upper() || next < r.lower()) next = r.lower();
            float value = (float) next;
            runtime().scheduleAfterCommit(() -> {
                if (isMounted() && state.playing.peek()) {
                    state.playhead.set(value);
                    markDirty(DirtyDomain.PAINT);
                }
            });
        }

        /// Updates the playhead timestamp from a window-space pointer X coordinate.
        private void scrubTo(float x, Rect bounds) {
            float fraction = Math.clamp((x - bounds.x()) / Math.max(1f, bounds.width()), 0f, 1f);
            state.playhead.set(fraction * 60f);
        }

        /// Captures primary presses so scrubbing remains smooth outside the strip bounds.
        private void handlePointer(RoutedEventContext<PointerEvent> cx) {
            var ev = cx.event();
            var hits = runtime().lastHitTestSnapshot();
            var entry = hits == null ? null : hits.entry(this, null);
            if (entry == null) return;
            var dispatcher = runtime().inputDispatcher();
            if (ev.action() == PointerAction.DOWN && ev.button() <= 1 && dragPointer < 0) {
                dragPointer = ev.pointerId();
                dispatcher.setPointerCapture(dragPointer, this, null);
                scrubTo(ev.x(), entry.worldBounds());
                cx.preventDefault();
                cx.stopPropagation();
            } else if (ev.pointerId() == dragPointer) {
                if (ev.action() == PointerAction.MOVE) {
                    scrubTo(ev.x(), entry.worldBounds());
                } else if (ev.action() == PointerAction.UP || ev.action() == PointerAction.CANCEL) {
                    dispatcher.releasePointerCapture(dragPointer);
                    dragPointer = -1;
                }
                cx.preventDefault();
                cx.stopPropagation();
            }
        }

        /// Reserves a full-width strip of comfortable height.
        @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float w = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 600f;
            var size = limits.constrain(new Size(w, 84f));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Cached selection band, baseline and waveform peaks.
        private DisplayList waveform = DisplayList.EMPTY;
        /// Last recorded waveform dimensions and range.
        private float lastW, lastH;
        /// Selection bounds in seconds.
        private double lastLower, lastUpper;

        /// The waveform and selection only change on resize or range edits.
        private void recordWaveform(Canvas canvas, float w, float h) {
            var r = state.range.peek();
            float selX0 = (float) (r.lower() / 60.0) * w;
            float selX1 = (float) (r.upper() / 60.0) * w;
            canvas.fillRoundedRect(RoundedRect.of(selX0, 4f, Math.max(2f, selX1 - selX0), h - 8f, 6f), BAND);
            canvas.fillRect(new Rect(0, h / 2f - 0.5f, w, 1f), Brush.solid(Color.argb8(0x28ffffff)));
            float gap = 3f;
            float barW = Math.max(2f, (w - gap * (SAMPLES.length - 1)) / SAMPLES.length);
            for (int i = 0; i < SAMPLES.length; i++) {
                float x = i * (barW + gap);
                float sec = (i + 0.5f) * 60f / SAMPLES.length;
                boolean inside = sec >= r.lower() && sec <= r.upper();
                float barH = Math.max(6f, SAMPLES[i] * (h - 20f));
                canvas.fillRoundedRect(RoundedRect.of(x, (h - barH) / 2f, barW, barH, barW / 2f),
                        inside ? SELECTED : DIMMED);
            }
            // Selection edge ticks.
            canvas.fillRect(new Rect(selX0, 2f, 2f, h - 4f), SELECTED);
            canvas.fillRect(new Rect(Math.max(0f, selX1 - 2f), 2f, 2f, h - 4f), SELECTED);
        }

        /// Reuses the static peak geometry while advancing the playhead.
        @Override public void paintOverlay(Canvas canvas, Rect area) {
            float w = area.width();
            float h = area.height();
            if (w <= 0 || h <= 0) return;
            var range = state.range.peek();
            if (lastW != w || lastH != h || lastLower != range.lower() || lastUpper != range.upper()) {
                waveform = DisplayList.record(c -> recordWaveform(c, w, h));
                lastW = w;
                lastH = h;
                lastLower = range.lower();
                lastUpper = range.upper();
            }
            canvas.drawDisplayList(waveform);
            // Playhead line and top diamond cap.
            float px = Math.clamp(state.playhead.peek() / 60f, 0f, 1f) * w;
            canvas.fillRect(new Rect(px - 1f, 0f, 2f, h), PLAYHEAD);
            var diamond = Path.builder();
            diamond.moveTo(px, 0f);
            diamond.lineTo(px + 5f, 5f);
            diamond.lineTo(px, 10f);
            diamond.lineTo(px - 5f, 5f);
            diamond.closePath();
            canvas.fillPath(diamond.build(), cloud.oruto.scene.FillRule.NON_ZERO, PLAYHEAD);
        }
    }
}
