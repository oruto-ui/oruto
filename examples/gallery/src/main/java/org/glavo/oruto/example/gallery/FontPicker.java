package org.glavo.oruto.example.gallery;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.EnvironmentProvider;
import org.glavo.oruto.core.component.SwitchWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.EventPhase;
import org.glavo.oruto.core.input.KeyAction;
import org.glavo.oruto.core.input.PhysicalKey;
import org.glavo.oruto.core.input.PointerAction;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.OverlayPainter;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.AnchorGravity;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexLayoutData;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.core.widgets.VirtualListWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.FontFallbackChain;
import org.glavo.oruto.text.FontSlant;
import org.glavo.oruto.text.FontSynthesis;
import org.glavo.oruto.text.TextAlign;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.TextLayoutConstraints;
import org.glavo.oruto.text.TextLayoutEngine;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.text.TextOverflow;
import org.glavo.oruto.text.TextParagraph;
import org.glavo.oruto.text.TextStyle;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.theme.material3.M3Ripple;
import org.glavo.oruto.theme.material3.M3StateLayer;
import org.glavo.oruto.theme.material3.Material3Theme;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.widgets.icon.StandardIcon;
import org.glavo.oruto.widgets.icon.VectorIcons;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.Theme;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// JetBrains IDE-style searchable WYSIWYG font selector with anchored popup and grouped virtualized rows.
@NotNullByDefault
final class FontPicker {
    /// Target role controlling presets, default fallback stack, and reset value.
    enum Mode {
        /// Global application chrome font.
        UI,
        /// Independent Typography & i18n variable specimen font.
        SPECIMEN,
        /// Code Editor monospace font.
        EDITOR
    }

    /// Callback opening the anchored popup surface owned by the host window session.
    @FunctionalInterface
    interface Opener {
        /// Opens (or toggles closed) a font picker popup anchored to the given trigger widget.
        void open(Widget anchorWidget, Mode mode, ReadableSignal<String> selected, Consumer<String> onSelect);
    }

    /// Popup root paired with its search field so the host can focus it immediately after mounting.
    @NotNullByDefault
    record PopupView(Widget root, TextInput searchInput) {}

    /// Discriminator for grouped rows inside the popup VirtualList.
    private enum Kind {
        /// Non-interactive section caption.
        SECTION,
        /// Curated preset option (system default or generic CSS family).
        PRESET,
        /// Installed or runtime-loaded font family.
        FONT
    }

    /// Immutable row descriptor backing the popup VirtualList.
    @NotNullByDefault
    private record PickerItem(long id, Kind kind, String value, String label, String meta,
                              @Unmodifiable List<String> previewStack, boolean previewInOwnFont) {}

    /// Stable negative identifiers reserving space for section headers and preset rows.
    private static final long ID_SECTION_PRESETS = -1L;
    /// Stable identifier for the loaded custom fonts section caption.
    private static final long ID_SECTION_CUSTOM = -2L;
    /// Stable identifier for the installed system fonts section caption.
    private static final long ID_SECTION_INSTALLED = -3L;
    /// Stable identifier for the bundled fonts section caption.
    private static final long ID_SECTION_BUNDLED = -4L;
    /// Base identifier offset for preset rows.
    private static final long ID_PRESET_BASE = -100L;

    /// Utility container only.
    private FontPicker() {}

    /// Creates a ComboBox-style trigger rendering the active family name in its own typeface.
    static Widget trigger(GalleryState state, Mode mode, ReadableSignal<String> selected,
                          Supplier<String> labelSupplier, ReadableSignal<@Nullable Widget> activeAnchor,
                          Consumer<String> onSelect, Opener opener) {
        return new Trigger(state, mode, selected, labelSupplier, activeAnchor, onSelect, opener);
    }

    /// Returns the reset value for the given font target role.
    static String defaultValue(Mode mode) {
        return switch (mode) {
            case UI -> "system-ui";
            case SPECIMEN -> "";
            case EDITOR -> "monospace";
        };
    }

    /// Resolves the preview family stack used inside triggers and WYSIWYG popup rows.
    static @Unmodifiable List<String> previewStack(Mode mode, @Nullable String value) {
        return switch (mode) {
            case UI -> DemoFonts.familyStack(value);
            case SPECIMEN -> DemoFonts.specimenFamilyStack(value);
            case EDITOR -> DemoFonts.editorFamilyStack(value);
        };
    }

    /// Builds the floating popup content containing instant search, filters, WYSIWYG rows, and footer actions.
    static PopupView buildPopupContent(GalleryState state, DemoFonts fonts, Mode mode,
                                       ReadableSignal<String> selected, Consumer<String> onSelect,
                                       Runnable onLoadFontFile, @Nullable Widget catalogAction,
                                       Runnable dismiss, Runnable onUnmountCallback) {
        var m = state.messages();
        var query = Signal.of("");
        var filter = Signal.of("all");

        var items = Signal.computed(() -> buildItems(state, fonts, mode, query.get(), filter.get()));
        var matchCount = Signal.computed(() -> {
            int count = 0;
            for (var item : items.get()) {
                if (item.kind() != Kind.SECTION) count++;
            }
            return count;
        });

        var search = GalleryComponents.styledInput(TextInput.controlled(query, query::set));
        search.semanticName(m.tyFontSearch());
        search.onKey(EventPhase.AT_TARGET, cx -> {
            if (cx.event().action() == KeyAction.DOWN && cx.event().physicalKey() == PhysicalKey.ENTER) {
                for (var item : items.peek()) {
                    if (item.kind() != Kind.SECTION) {
                        onSelect.accept(item.value());
                        dismiss.run();
                        cx.preventDefault();
                        cx.stopPropagation();
                        return;
                    }
                }
            }
        });

        var filters = FlexWidget.create(FlexDirection.INLINE).gap(6f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                filterChip(state, filter, "all", m.tyFilterAll()),
                filterChip(state, filter, "variable", m.tyFilterVar()),
                filterChip(state, filter, "custom", m.tyFilterCustom()),
                FlexLayoutData.grow(1).applyTo(BoxWidget.create()),
                GalleryComponents.badge(() -> state.messages().tyFontCount(matchCount.get()),
                        GalleryComponents.Tone.NEUTRAL));

        var body = SwitchWidget.of(Signal.computed(() -> matchCount.get() == 0), empty -> {
            if (empty) {
                return BoxWidget.create().style(s -> s.paddingInline(14f).paddingBlock(18f))
                        .child(GalleryComponents.text(state.messages().tyNoFonts(), 12.5f, 400, true).maxLines(2));
            }
            return new VirtualListWidget<>(items, PickerItem::id,
                    (item, index) -> pickerRow(state, item, selected, onSelect, dismiss),
                    34f, 96f, 24, AnchorGravity.START);
        });

        var footer = FlexWidget.create(FlexDirection.INLINE).gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                ActionButtonWidget.of(m.fontLoadFile(), () -> {
                    dismiss.run();
                    onLoadFontFile.run();
                }).size(ControlSize.S).variant(ControlVariant.ACCENT).controlStyle(ControlStyle.QUIET),
                FlexLayoutData.grow(1).applyTo(BoxWidget.create()),
                ActionButtonWidget.of(m.fontReset(), () -> {
                    onSelect.accept(defaultValue(mode));
                    dismiss.run();
                }).size(ControlSize.S).variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.QUIET));

        var controls = FlexWidget.create(FlexDirection.BLOCK).gap(8f).crossAxisAlignment(CrossAxisAlignment.STRETCH);
        if (catalogAction == null) controls.children(search, filters);
        else controls.children(search, filters, catalogAction);
        var header = BoxWidget.create().style(s -> s.paddingInline(12f).paddingBlock(10f)).child(controls);
        var footerWrap = BoxWidget.create().style(s -> s.paddingInline(10f).paddingBlock(8f)).child(footer);

        var card = BoxWidget.create().clipContent(true).child(
                FlexWidget.create(FlexDirection.BLOCK).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        header,
                        GalleryComponents.divider(false),
                        FlexLayoutData.grow(1).applyTo(body),
                        GalleryComponents.divider(false),
                        footerWrap));
        card.style(s -> s
                .rounded(12f).borderWidth(1f)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(card.environment()).palette().surfaceElevated()))
                .bind(StyleKey.BORDER_COLOR, () -> Theme.from(card.environment()).palette().border())
                .bind(StyleKey.FONT_FAMILY, () -> DemoFonts.familyStack(state.uiFontFamily.get())));

        var horizontal = new EnvironmentProvider(
                Environment.empty().with(Environment.WRITING_MODE, WritingMode.HORIZONTAL_TB), card);
        return new PopupView(new PopupSurfaceBox(horizontal, onUnmountCallback), search);
    }

    /// Groups matching presets and font families by source.
    private static @Unmodifiable List<PickerItem> buildItems(GalleryState state, DemoFonts fonts, Mode mode,
                                                             String rawQuery, String filter) {
        state.fontCatalogRevision.get();
        var m = state.messages();
        String query = rawQuery.trim().toLowerCase(Locale.ROOT);
        var out = new ArrayList<PickerItem>();

        if ("all".equals(filter)) {
            var presets = buildPresets(mode, m);
            var matchedPresets = new ArrayList<PickerItem>(presets.size());
            for (var preset : presets) {
                if (query.isEmpty()
                        || preset.label().toLowerCase(Locale.ROOT).contains(query)
                        || preset.value().toLowerCase(Locale.ROOT).contains(query)) {
                    matchedPresets.add(preset);
                }
            }
            if (!matchedPresets.isEmpty()) {
                out.add(sectionItem(ID_SECTION_PRESETS, m.fontGroupPresets()));
                out.addAll(matchedPresets);
            }
        }

        var custom = new ArrayList<PickerItem>();
        var installed = new ArrayList<PickerItem>();
        var bundled = new ArrayList<PickerItem>();
        for (var entry : fonts.catalog()) {
            if ("variable".equals(filter) && !entry.variable()) continue;
            if ("custom".equals(filter) && !entry.custom()) continue;
            if (!query.isEmpty() && !entry.name().toLowerCase(Locale.ROOT).contains(query)) continue;
            boolean ownFont = !DemoFonts.isSymbolFont(entry.name());
            var item = new PickerItem(entry.id(), Kind.FONT, entry.name(), entry.name(),
                    compactMeta(entry, m), previewStack(mode, entry.name()), ownFont);
            switch (entry.origin()) {
                case CUSTOM -> custom.add(item);
                case SYSTEM -> installed.add(item);
                case BUNDLED -> bundled.add(item);
            }
        }

        if (!custom.isEmpty()) {
            out.add(sectionItem(ID_SECTION_CUSTOM, m.fontGroupCustom()));
            out.addAll(custom);
        }
        if (!installed.isEmpty()) {
            out.add(sectionItem(ID_SECTION_INSTALLED, m.fontGroupInstalled()));
            out.addAll(installed);
        }
        if (!bundled.isEmpty()) {
            out.add(sectionItem(ID_SECTION_BUNDLED, m.fontGroupBundled()));
            out.addAll(bundled);
        }
        return List.copyOf(out);
    }

    /// Creates a non-interactive section caption entry.
    private static PickerItem sectionItem(long id, String caption) {
        return new PickerItem(id, Kind.SECTION, "", caption, "", List.of("system-ui"), false);
    }

    /// Builds role-appropriate preset options rendered in their corresponding fallback stacks.
    private static @Unmodifiable List<PickerItem> buildPresets(Mode mode, StudioMessages m) {
        return switch (mode) {
            case UI -> List.of(
                    preset(0, "system-ui", m.fontSystemDefault(), mode),
                    preset(1, "sans-serif", m.fontSans(), mode),
                    preset(2, "serif", m.fontSerif(), mode),
                    preset(3, "monospace", m.fontMono(), mode));
            case SPECIMEN -> List.of(
                    preset(0, "", m.tySpecimenAuto(), mode),
                    preset(1, "system-ui", m.fontSystemDefault(), mode),
                    preset(2, "sans-serif", m.fontSans(), mode),
                    preset(3, "serif", m.fontSerif(), mode),
                    preset(4, "monospace", m.fontMono(), mode));
            case EDITOR -> List.of(
                    preset(0, "monospace", m.fontMonoAuto(), mode),
                    preset(1, "system-ui", m.fontSystemDefault(), mode),
                    preset(2, "sans-serif", m.fontSans(), mode),
                    preset(3, "serif", m.fontSerif(), mode));
        };
    }

    /// Constructs one preset item descriptor.
    private static PickerItem preset(int index, String value, String label, Mode mode) {
        return new PickerItem(ID_PRESET_BASE - index, Kind.PRESET, value, label, "", previewStack(mode, value), true);
    }

    /// Formats concise capability badges for popup rows.
    private static String compactMeta(DemoFonts.FontFamilyEntry entry, StudioMessages m) {
        var parts = new ArrayList<String>(3);
        if (entry.custom()) parts.add(m.tyMetaCustom());
        if (entry.variable()) parts.add(m.tyMetaVar());
        if (entry.color()) parts.add(m.tyMetaColor());
        return String.join(" · ", parts);
    }

    /// Creates a popup filter chip bound to the ephemeral filter signal.
    private static Widget filterChip(GalleryState state, Signal<String> filter, String key, String label) {
        var selected = Signal.computed(() -> filter.get().equals(key));
        return new GalleryComponents.FilterChip(selected, label, () -> filter.set(key));
    }

    /// Builds one recyclable VirtualList slot switching cleanly between section captions and selectable rows.
    private static Widget pickerRow(GalleryState state, ReadableSignal<PickerItem> item,
                                    ReadableSignal<String> selected, Consumer<String> onSelect, Runnable dismiss) {
        return SwitchWidget.of(Signal.computed(() -> item.get().kind() == Kind.SECTION), isSection -> {
            if (isSection) {
                var label = GalleryComponents.boundText(() -> item.get().label(), 10.5f, 700, true).maxLines(1);
                return BoxWidget.create().style(s -> s.paddingInline(12f).paddingBlock(8f)).child(label);
            }
            return optionRow(state, item, selected, onSelect, dismiss);
        });
    }

    /// Builds a clickable WYSIWYG font option row with active checkmark and capability metadata.
    private static Widget optionRow(GalleryState state, ReadableSignal<PickerItem> item,
                                    ReadableSignal<String> selected, Consumer<String> onSelect, Runnable dismiss) {
        var check = new CheckMark(item, selected);
        var name = TextWidget.bind(() -> item.get().label())
                .selectable(false).maxLines(1).overflow(TextOverflow.ELLIPSIS);
        name.style(s -> s
                .fontSize(13f)
                .bind(StyleKey.FONT_FAMILY, () -> {
                    var entry = item.get();
                    return entry.previewInOwnFont() ? entry.previewStack()
                            : DemoFonts.familyStack(state.uiFontFamily.get());
                })
                .bind(StyleKey.FOREGROUND, () -> Theme.from(name.environment()).palette().textPrimary()));

        var meta = GalleryComponents.boundText(() -> item.get().meta(), 10.5f, 500, true)
                .selectable(false).maxLines(1);

        var row = BoxWidget.create().child(
                FlexWidget.create(FlexDirection.INLINE).gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                        .children(check, FlexLayoutData.grow(1).applyTo(name), meta));
        row.style(s -> s
                .rounded(6f).paddingInline(10f).paddingBlock(6f)
                .bind(StyleKey.BACKGROUND, () -> {
                    var p = Theme.from(row.environment()).palette();
                    boolean active = selected.get().equals(item.get().value());
                    return Brush.solid(active ? p.selectionFill() : Color.TRANSPARENT);
                })
                .pseudo(PseudoState.HOVERED, h -> h.bind(StyleKey.BACKGROUND,
                        () -> Brush.solid(Theme.from(row.environment()).palette().surfaceHover()))));

        var click = new OptionRowBox(row, () -> {
            var entry = item.peek();
            if (entry.kind() == Kind.SECTION) return;
            onSelect.accept(entry.value());
            dismiss.run();
        });
        return BoxWidget.create().style(s -> s.paddingInline(6f).paddingBlock(1f)).child(click);
    }

    /// Clickable container handling pointer release/press cleanly across child labels.
    @NotNullByDefault
    private static final class OptionRowBox extends ContainerWidget {
        /// Inner styled row widget.
        private final BoxWidget content;

        /// Attaches pointer handlers invoking onPick.
        OptionRowBox(BoxWidget content, Runnable onPick) {
            this.content = content;
            children(content);
            onPointer(EventPhase.AT_TARGET, cx -> {
                if (cx.event().action() == PointerAction.DOWN && cx.event().button() <= 1) {
                    onPick.run();
                    cx.preventDefault();
                    cx.stopPropagation();
                }
            });
            onPointer(EventPhase.BUBBLING, cx -> {
                if (cx.event().action() == PointerAction.DOWN && cx.event().button() <= 1) {
                    onPick.run();
                    cx.preventDefault();
                    cx.stopPropagation();
                }
            });
        }

        /// Measures the inner styled row directly.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var metrics = cx.layout(content, limits, false);
            cx.place(content, 0f, 0f);
            return metrics;
        }
    }

    /// Compact 16x16 checkmark indicator shown only on the currently selected font row.
    @NotNullByDefault
    private static final class CheckMark extends Widget implements OverlayPainter {
        /// Recycled row item signal.
        private final ReadableSignal<PickerItem> item;
        /// Authoritative active value signal.
        private final ReadableSignal<String> selected;

        /// Binds the checkmark to row and selection signals.
        CheckMark(ReadableSignal<PickerItem> item, ReadableSignal<String> selected) {
            this.item = item;
            this.selected = selected;
            focusable(false);
        }

        /// Invalidates paint whenever either signal changes.
        @Override
        protected void onMount() {
            watchPaint(() -> {
                item.get();
                selected.get();
            });
        }

        /// Reserves a fixed 16x16 leading gutter so labels stay aligned.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var size = limits.constrain(new Size(16f, 16f));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Draws the Spectrum accent checkmark when active.
        @Override
        public void paintOverlay(Canvas canvas, Rect area) {
            if (!selected.peek().equals(item.peek().value())) return;
            var accent = Theme.from(environment()).palette().accent();
            VectorIcons.paint(canvas, StandardIcon.CHECK, area, accent, 1.8f);
        }
    }

    /// Root wrapper notifying the host window session when the popup unmounts (including outside press or Escape).
    @NotNullByDefault
    private static final class PopupSurfaceBox extends ContainerWidget {
        /// Wrapped popup content.
        private final Widget child;
        /// Callback invoked on unmount.
        private final Runnable onUnmountCallback;

        /// Wraps the popup view with a lifecycle callback.
        PopupSurfaceBox(Widget child, Runnable onUnmountCallback) {
            this.child = child;
            this.onUnmountCallback = onUnmountCallback;
            children(child);
        }

        /// Clears the active trigger reference on popup teardown.
        @Override
        protected void onUnmount() {
            onUnmountCallback.run();
            super.onUnmount();
        }

        /// Measures the wrapped popup content tightly.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var metrics = cx.layout(child, limits, false);
            cx.place(child, 0f, 0f);
            return metrics;
        }
    }

    /// ComboBox-style font picker trigger component preserving keyboard focus and live WYSIWYG shaping.
    @NotNullByDefault
    private static final class Trigger extends Component {
        /// Shared gallery state.
        private final GalleryState state;
        /// Target font role.
        private final Mode mode;
        /// Active family value signal.
        private final ReadableSignal<String> selected;
        /// Display label resolver.
        private final Supplier<String> labelSupplier;
        /// Currently open trigger widget, if any.
        private final ReadableSignal<@Nullable Widget> activeAnchor;
        /// Selection sink passed to the popup opener.
        private final Consumer<String> onSelect;
        /// Popup launcher.
        private final Opener opener;

        /// Creates a reactive font picker trigger.
        Trigger(GalleryState state, Mode mode, ReadableSignal<String> selected, Supplier<String> labelSupplier,
                ReadableSignal<@Nullable Widget> activeAnchor, Consumer<String> onSelect, Opener opener) {
            this.state = state;
            this.mode = mode;
            this.selected = selected;
            this.labelSupplier = labelSupplier;
            this.activeAnchor = activeAnchor;
            this.onSelect = onSelect;
            this.opener = opener;
        }

        /// Builds the interactive Button backed by a WYSIWYG ComboBox-like skin.
        @Override
        protected Widget build(BuildContext cx) {
            String[] labelRef = {labelSupplier.get()};
            var holder = new Button[1];
            var button = Button.of(labelRef[0], () -> opener.open(holder[0], mode, selected, onSelect));
            holder[0] = button;
            @Nullable String tag = testTag();
            if (tag != null) button.testTag(tag);
            button.skin(new TriggerSkin(mode, selected, labelRef, activeAnchor));
            button.onKey(EventPhase.AT_TARGET, eventCx -> {
                if (eventCx.event().action() == KeyAction.DOWN
                        && eventCx.event().physicalKey() == PhysicalKey.DOWN) {
                    opener.open(button, mode, selected, onSelect);
                    eventCx.preventDefault();
                    eventCx.stopPropagation();
                }
            });
            cx.scope().effect(() -> {
                selected.get();
                labelRef[0] = labelSupplier.get();
                state.uiFontFamily.get();
                state.theme.get();
                activeAnchor.get();
                if (button.isMounted()) {
                    cx.runtime().scheduleAfterCommit(() -> {
                        if (button.isMounted()) {
                            button.semanticName(labelRef[0]);
                            button.markDirty(DirtyDomain.LAYOUT);
                            button.markDirty(DirtyDomain.PAINT);
                        }
                    });
                }
            });
            return button;
        }
    }

    /// Picker trigger shaping the selected font name in its own typeface.
    @NotNullByDefault
    private static final class TriggerSkin implements ControlSkin<Button> {
        /// Material ink remains inside the outlined field.
        private final M3Ripple ripple = new M3Ripple();

        /// Tracks contacts while the Material theme is active.
        @Override public void onPointer(Button c, RoutedEventContext<PointerEvent> cx) {
            if (GalleryComponents.m3Tokens(c.environment()) != null && !c.isDisabled()) ripple.handlePointer(c, cx);
            else ripple.detach();
        }

        /// Stops any unfinished splash on removal.
        @Override public void uninstall(Button c) { ripple.detach(); }

        /// Matches other picker triggers across density changes.
        private static float triggerHeight(Theme theme) {
            return theme.extension(Material3Tokens.class) == null ? theme.height(ControlSize.M)
                    : Material3Theme.controlHeight(theme, ControlSize.M);
        }

        /// Target font role.
        private final Mode mode;
        /// Selected family value.
        private final ReadableSignal<String> selected;
        /// Latest localized display label updated by the owning Trigger effect.
        private final String[] labelRef;
        /// Signal identifying which trigger currently owns the open popup.
        private final ReadableSignal<@Nullable Widget> activeAnchor;
        /// Cached shaped text layout.
        private @Nullable TextLayoutResult layout;
        /// Reused text layout engine.
        private final TextLayoutEngine textEngine = new TextLayoutEngine();
        /// Family value used for the cached layout.
        private @Nullable String cachedValue;
        /// Display label used for the cached layout.
        private @Nullable String cachedLabel;
        /// Fallback font chain used for the cached layout.
        private @Nullable FontFallbackChain cachedUiFonts;

        /// Configures the trigger skin.
        TriggerSkin(Mode mode, ReadableSignal<String> selected, String[] labelRef,
                    ReadableSignal<@Nullable Widget> activeAnchor) {
            this.mode = mode;
            this.selected = selected;
            this.labelRef = labelRef;
            this.activeAnchor = activeAnchor;
        }

        /// Shapes the active label in its own family stack when safe, falling back to UI fonts.
        private TextLayoutResult shape(Button c) {
            var env = c.environment();
            String value = selected.peek();
            String label = labelRef[0];
            var uiChain = env.get(TextWidget.FONTS);
            var chain = uiChain;
            @Nullable var manager = env.get(Environment.FONT_MANAGER);
            if (manager != null && !DemoFonts.isSymbolFont(value)) {
                try {
                    chain = manager.resolveChain(previewStack(mode, value), 400f, FontSlant.NORMAL,
                            FontSynthesis.ALL, env.get(Environment.LOCALE));
                } catch (IllegalStateException ignored) {
                    chain = uiChain;
                }
            }
            cachedValue = value;
            cachedLabel = label;
            cachedUiFonts = uiChain;
            var style = TextStyle.builder(chain, Theme.from(env).fontSize(ControlSize.M)).build();
            var limits = new TextLayoutConstraints(Float.POSITIVE_INFINITY,
                    env.get(Environment.WRITING_MODE), env.get(Environment.TEXT_DIRECTION),
                    TextAlign.START, 0, 64);
            return textEngine.layout(TextParagraph.of(label, style), limits);
        }

        /// Reports density-aware ComboBox trigger size.
        @Override
        public float intrinsic(Button c, IntrinsicKind kind, float crossExtent) {
            var theme = Theme.from(c.environment());
            boolean vertical = c.environment().get(Environment.WRITING_MODE).isVertical();
            boolean inlineKind = kind == IntrinsicKind.MIN_INLINE || kind == IntrinsicKind.MAX_INLINE;
            float block = triggerHeight(theme);
            if (!inlineKind) return block;
            return vertical ? 160f : kind == IntrinsicKind.MIN_INLINE ? 168f : 224f;
        }

        /// Measures the trigger to fit cleanly inside form columns and inspectors.
        @Override
        public LayoutMetrics measure(Button c, LayoutContext cx, BoxConstraints limits) {
            var theme = Theme.from(c.environment());
            boolean vertical = c.environment().get(Environment.WRITING_MODE).isVertical();
            layout = shape(c);
            float block = triggerHeight(theme);
            if (vertical) {
                float targetH = Float.isFinite(limits.maxHeight()) ? Math.min(limits.maxHeight(), 180f) : 160f;
                var size = limits.constrain(new Size(block, Math.max(96f, targetH)));
                return LayoutMetrics.of(size.width(), size.height());
            }
            float targetW = Float.isFinite(limits.maxWidth()) ? limits.maxWidth() : 224f;
            var size = limits.constrain(new Size(Math.max(140f, targetW), block));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Paints the rounded trigger, chevron glyph, WYSIWYG label, and focus ring.
        @Override
        public void paint(Button c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            var env = c.environment();
            var p = Theme.from(env).palette();
            boolean open = activeAnchor.peek() == c;
            boolean disabled = c.isDisabled();
            int mask = c.pseudoStateMask();
            boolean pressed = !disabled && (mask & PseudoState.PRESSED.mask()) != 0;
            boolean hover = !disabled && (mask & PseudoState.HOVERED.mask()) != 0;
            @Nullable var tokens = GalleryComponents.m3Tokens(env);
            if (tokens != null) {
                var colors = tokens.colors();
                boolean focused = (mask & PseudoState.FOCUSED.mask()) != 0;
                boolean active = !disabled && (open || pressed || focused);
                float stroke = active ? 2f : 1f;
                float radius = tokens.shapes().extraSmall();
                var shape = RoundedRect.of(box, CornerRadii.all(radius));
                canvas.fillRoundedRect(shape, Brush.solid(colors.surface()));
                var edge = disabled ? M3StateLayer.overlayColor(colors.onSurface(), 0.12f)
                        : active ? colors.primary() : hover ? colors.onSurface() : colors.outline();
                canvas.strokeRoundedRect(RoundedRect.of(box.inset(stroke / 2f, stroke / 2f),
                        CornerRadii.all(radius - stroke / 2f)), stroke, Brush.solid(edge));
                if (!disabled) {
                    float alpha = M3StateLayer.alpha(hover, focused, (pressed || open) && !ripple.isVisible(), false);
                    if (alpha > 0f) canvas.fillRoundedRect(shape, Brush.solid(M3StateLayer.overlayColor(colors.onSurface(), alpha)));
                    ripple.paint(canvas, box, shape, colors.onSurface());
                }
            } else {
                var fill = disabled ? p.surfaceSubtle() : pressed ? p.surfaceActive()
                        : hover ? p.surfaceHover() : p.surface();
                var border = open ? p.accent() : disabled ? p.borderSubtle()
                        : hover ? p.borderStrong() : p.border();
                var shape = RoundedRect.of(box.x(), box.y(), box.width(), box.height(), 6f);
                canvas.fillRoundedRect(shape, Brush.solid(fill));
                canvas.strokeRoundedRect(shape, 1f, Brush.solid(border));
            }

            var value = selected.peek();
            var label = labelRef[0];
            var uiChain = env.get(TextWidget.FONTS);
            if (layout == null || !value.equals(cachedValue) || !label.equals(cachedLabel) || uiChain != cachedUiFonts) {
                layout = shape(c);
            }
            var shaped = layout;
            var ink = disabled ? p.textDisabled() : tokens != null ? tokens.colors().onSurface() : p.textPrimary();
            boolean vertical = env.get(Environment.WRITING_MODE).isVertical();
            boolean rtl = !vertical && env.get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            var iconRect = vertical
                    ? new Rect(box.centerX() - 7f, box.maxY() - 20f, 14f, 14f)
                    : new Rect(rtl ? box.x() + 8f : box.maxX() - 22f, box.centerY() - 7f, 14f, 14f);
            VectorIcons.paint(canvas, open ? StandardIcon.CHEVRON_UP : StandardIcon.CHEVRON_DOWN, iconRect, ink, 1.5f);

            var textRect = vertical
                    ? new Rect(box.x(), box.y() + 10f, box.width(), Math.max(0f, box.height() - 34f))
                    : new Rect(box.x() + (rtl ? 26f : 10f), box.y(), Math.max(0f, box.width() - 36f), box.height());
            canvas.withClip(textRect, clip -> {
                if (vertical) {
                    clip.drawGlyphRuns(shaped.glyphRuns(),
                            textRect.centerX() - shaped.extent().width() / 2f, textRect.y(), Brush.solid(ink));
                } else {
                    float tx = rtl ? textRect.maxX() - shaped.extent().width() : textRect.x();
                    clip.drawGlyphRuns(shaped.glyphRuns(),
                            tx, textRect.centerY() - shaped.extent().height() / 2f, Brush.solid(ink));
                }
            });
            if ((mask & PseudoState.FOCUS_VISIBLE.mask()) != 0 && !disabled) {
                var inset = box.inset(1f, 1f);
                canvas.strokeRoundedRect(RoundedRect.of(inset, CornerRadii.all(5f)),
                        2f, Brush.solid(p.focusRing()));
            }
        }
    }
}
