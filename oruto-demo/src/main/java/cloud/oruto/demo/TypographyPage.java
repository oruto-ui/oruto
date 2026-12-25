package cloud.oruto.demo;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.reactive.ReadableSignal;
import cloud.oruto.base.reactive.Signal;
import cloud.oruto.core.animation.Easing;
import cloud.oruto.core.component.EnvironmentProvider;
import cloud.oruto.core.component.Switch;
import cloud.oruto.core.component.Widget;
import cloud.oruto.core.control.TextInput;
import cloud.oruto.core.environment.Environment;
import cloud.oruto.core.style.StyleKey;
import cloud.oruto.core.style.TweenTransition;
import cloud.oruto.core.widgets.AnchorGravity;
import cloud.oruto.core.widgets.Box;
import cloud.oruto.core.widgets.CrossAxisAlignment;
import cloud.oruto.core.widgets.Flex;
import cloud.oruto.core.widgets.FlexDirection;
import cloud.oruto.core.widgets.FlexItem;
import cloud.oruto.core.widgets.RichTextWidget;
import cloud.oruto.core.widgets.TextSpan;
import cloud.oruto.core.widgets.TextWidget;
import cloud.oruto.core.widgets.VirtualList;
import cloud.oruto.font.TableTag;
import cloud.oruto.text.FontFeature;
import cloud.oruto.text.FontSlant;
import cloud.oruto.text.Hyphens;
import cloud.oruto.text.TextAlign;
import cloud.oruto.text.TextDecoration;
import cloud.oruto.text.TextDirection;
import cloud.oruto.text.TextOverflow;
import cloud.oruto.text.WritingMode;
import cloud.oruto.widgets.ActionButton;
import cloud.oruto.widgets.ToggleSwitch;
import cloud.oruto.widgets.theme.ControlSize;
import cloud.oruto.widgets.theme.ControlStyle;
import cloud.oruto.widgets.theme.ControlVariant;
import cloud.oruto.widgets.theme.Theme;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Dedicated typography laboratory showcasing variable axes, OpenType features, emoji, RTL, and vertical scripts.
@NotNullByDefault
final class TypographyPage {
    /// Utility container only.
    private TypographyPage() {}

    /// Builds the Typography & i18n page.
    static Widget build(GalleryState state, DemoFonts fonts, Consumer<@Nullable Locale> selectLocale,
                        Supplier<Boolean> isAutoLocale, Consumer<String> selectUiFont, Runnable onLoadFontFile) {
        var m = state.messages();
        return Flex.create(FlexDirection.BLOCK).gap(18f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                GalleryComponents.pageHeader(m.tyEyebrow(), m.tyTitle(), m.tySubtitle(), null),
                fontManagerCard(state, fonts, selectUiFont, onLoadFontFile),
                variableFontCard(state, selectUiFont),
                richTextCard(state),
                globalScriptsCard(state, selectLocale, isAutoLocale));
    }

    /// Global UI font switcher, local font file loader, and searchable catalog of installed and loaded families.
    private static Widget fontManagerCard(GalleryState state, DemoFonts fonts, Consumer<String> selectUiFont,
                                          Runnable onLoadFontFile) {
        var m = state.messages();
        var headerActions = Flex.create(FlexDirection.INLINE).gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                ActionButton.of(m.fontLoadFile(), onLoadFontFile)
                        .size(ControlSize.S).variant(ControlVariant.ACCENT).controlStyle(ControlStyle.OUTLINE),
                ActionButton.of(m.fontReset(), () -> {
                    state.specimenFontFamily.set("");
                    selectUiFont.accept("system-ui");
                }).size(ControlSize.S).variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.QUIET));

        var uiChips = Flex.create(FlexDirection.INLINE).gap(6f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                GalleryComponents.fieldLabel(m.tyUiFont()),
                GalleryComponents.badge(state::uiFontDisplayLabel, GalleryComponents.Tone.ACCENT),
                uiFontChip(state, "system-ui", m.fontSystemDefault(), selectUiFont),
                uiFontChip(state, "sans-serif", m.fontSans(), selectUiFont),
                uiFontChip(state, "serif", m.fontSerif(), selectUiFont),
                uiFontChip(state, "monospace", m.fontMono(), selectUiFont));

        var filteredFonts = Signal.computed(() -> {
            state.fontCatalogRevision.get();
            String query = state.fontSearch.get().trim().toLowerCase(Locale.ROOT);
            String filter = state.fontFilter.get();
            var catalog = fonts.catalog();
            var out = new ArrayList<DemoFonts.FontFamilyEntry>(catalog.size());
            for (var entry : catalog) {
                if ("variable".equals(filter) && !entry.variable()) continue;
                if ("custom".equals(filter) && !entry.custom()) continue;
                if (!query.isEmpty() && !entry.name().toLowerCase(Locale.ROOT).contains(query)) continue;
                out.add(entry);
            }
            return List.copyOf(out);
        });

        var search = GalleryComponents.styledInput(TextInput.controlled(state.fontSearch, state.fontSearch::set));
        search.semanticName(m.tyFontSearch());
        var filterBar = Flex.create(FlexDirection.INLINE).gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                state.vertical() ? Box.create().width(38f).child(search) : FlexItem.grow(1).applyTo(search),
                fontFilterChip(state, "all", m.tyFilterAll()),
                fontFilterChip(state, "variable", m.tyFilterVar()),
                fontFilterChip(state, "custom", m.tyFilterCustom()),
                GalleryComponents.badge(() -> state.messages().tyFontCount(filteredFonts.get().size()),
                        GalleryComponents.Tone.NEUTRAL));

        var list = new VirtualList<>(filteredFonts, DemoFonts.FontFamilyEntry::id,
                (item, index) -> fontRow(state, item, selectUiFont), 38f, 120f, 24, AnchorGravity.START);
        var browserBody = Switch.of(Signal.computed(() -> filteredFonts.get().isEmpty()), empty -> {
            if (empty) {
                return Box.create().style(s -> s.paddingInline(14f).paddingBlock(14f))
                        .child(GalleryComponents.text(state.messages().tyNoFonts(), 12.5f, 400, true).maxLines(2));
            }
            return list;
        });

        var listFrame = Box.create().height(188f).clipContent(true).child(
                new EnvironmentProvider(
                        Environment.empty().with(Environment.WRITING_MODE, WritingMode.HORIZONTAL_TB),
                        browserBody));
        listFrame.style(s -> s.rounded(10f).borderWidth(1f)
                .bind(StyleKey.BORDER_COLOR, () -> Theme.from(listFrame.environment()).palette().borderSubtle()));

        return GalleryComponents.surfaceCard(
                Flex.create(FlexDirection.BLOCK).gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        GalleryComponents.sectionHeader(m.tyFontTitle(), m.tyFontHelp(), headerActions),
                        uiChips,
                        GalleryComponents.divider(state.vertical()),
                        filterBar,
                        listFrame));
    }

    /// Creates a quick-switch chip for generic or default global UI fonts.
    private static Widget uiFontChip(GalleryState state, String family, String label, Consumer<String> selectUiFont) {
        var selected = Signal.computed(() -> state.uiFontFamily.get().equals(family));
        return new GalleryComponents.FilterChip(selected, label, () -> selectUiFont.accept(family));
    }

    /// Creates a filter chip narrowing the installed font browser.
    private static Widget fontFilterChip(GalleryState state, String key, String label) {
        var selected = Signal.computed(() -> state.fontFilter.get().equals(key));
        return new GalleryComponents.FilterChip(selected, label, () -> state.fontFilter.set(key));
    }

    /// Renders one recycled row inside the virtualized installed and loaded font catalog.
    private static Widget fontRow(GalleryState state, ReadableSignal<DemoFonts.FontFamilyEntry> item,
                                  Consumer<String> selectUiFont) {
        var m = state.messages();
        var name = GalleryComponents.boundText(() -> item.get().name(), 13f, 500, false).maxLines(1);
        var meta = GalleryComponents.boundText(() -> fontMeta(item.get(), state.messages()), 11f, 500, true).maxLines(1);
        var specimenBtn = ActionButton.of(m.tyUseSpecimen(), () -> state.specimenFontFamily.set(item.peek().name()))
                .bindLabel(() -> state.specimenFontFamily.get().equals(item.get().name())
                        ? state.messages().tyActiveSpecimen() : state.messages().tyUseSpecimen())
                .size(ControlSize.S).variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE);
        var uiBtn = ActionButton.of(m.tyUseUi(), () -> selectUiFont.accept(item.peek().name()))
                .bindLabel(() -> state.uiFontFamily.get().equals(item.get().name())
                        ? state.messages().tyActiveUi() : state.messages().tyUseUi())
                .size(ControlSize.S).variant(ControlVariant.ACCENT).controlStyle(ControlStyle.OUTLINE);

        var row = Box.create().child(
                Flex.create(FlexDirection.INLINE).gap(10f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                        .children(FlexItem.grow(1).applyTo(name), meta, specimenBtn, uiBtn));
        row.style(s -> s.paddingInline(12f).paddingBlock(5f).borderWidth(1f)
                .bind(StyleKey.BORDER_COLOR, () -> Theme.from(row.environment()).palette().borderSubtle()));
        return row;
    }

    /// Formats concise capability metadata for a font family entry.
    private static String fontMeta(DemoFonts.FontFamilyEntry entry, StudioMessages m) {
        var parts = new ArrayList<String>(4);
        if (entry.custom()) parts.add(m.tyMetaCustom());
        if (entry.variable()) parts.add(m.tyMetaVar());
        if (entry.color()) parts.add(m.tyMetaColor());
        parts.add(m.tyMetaFaces(entry.faceCount()));
        return String.join(" · ", parts);
    }

    /// Interactive variable font specimen with weight, size, stretch, slant, optical sizing, and rasterizer toggles.
    private static Widget variableFontCard(GalleryState state, Consumer<String> selectUiFont) {
        var m = state.messages();
        var input = GalleryComponents.styledInput(
                TextInput.controlled(state.typeHeadline, state.typeHeadline::set));
        input.testTag("typography.headline");

        var specimenBadge = GalleryComponents.badge(
                () -> state.messages().tySpecimenBadge(state.specimenFontFamily.get().isEmpty()
                        ? state.messages().tySpecimenAuto() : state.specimenFontFamily.get()),
                GalleryComponents.Tone.INFORMATIVE);
        var applyUiBtn = ActionButton.of(m.tyApplyUi(), () -> {
            String current = state.specimenFontFamily.peek();
            selectUiFont.accept(current.isEmpty() ? "system-ui" : current);
        }).size(ControlSize.S).variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.OUTLINE);
        var headerTrailing = Flex.create(FlexDirection.INLINE).gap(8f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER).children(specimenBadge, applyUiBtn);

        var specimen = TextWidget.bind(() -> state.typeHeadline.get().isBlank() ? m.tyDefaultHeadline() : state.typeHeadline.get())
                .maxLines(2).overflow(TextOverflow.ELLIPSIS);
        specimen.style(s -> s
                .transition(StyleKey.FONT_WEIGHT, new TweenTransition(120_000_000L, Easing.LINEAR))
                .bind(StyleKey.FONT_FAMILY, () -> DemoFonts.specimenFamilyStack(state.specimenFontFamily.get()))
                .bind(StyleKey.FONT_WEIGHT, state.typeWeight::get)
                .bind(StyleKey.FONT_SIZE, state.typeSize::get)
                .bind(StyleKey.FONT_STRETCH, state.typeStretch::get)
                .bind(StyleKey.FONT_SLANT, () -> state.typeItalic.get() ? FontSlant.ITALIC : FontSlant.NORMAL)
                .bind(StyleKey.FONT_OPTICAL_SIZING, state.typeOpticalSizing::get)
                .bind(StyleKey.FOREGROUND, () -> Theme.from(specimen.environment()).palette().textPrimary()));

        var specimenBox = GalleryComponents.subtlePanel(specimen);
        if (!state.vertical()) specimenBox.height(92f);

        var sliders = Flex.create(FlexDirection.INLINE).gap(18f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                FlexItem.grow(1).applyTo(GalleryComponents.sliderRow(m.tyWeight(), state.typeWeight, 100f, 900f, 10f,
                        v -> String.valueOf(Math.round(v)))),
                FlexItem.grow(1).applyTo(GalleryComponents.sliderRow(m.tySize(), state.typeSize, 14f, 44f, 1f,
                        v -> Math.round(v) + " px")),
                FlexItem.grow(1).applyTo(GalleryComponents.sliderRow(m.tyStretch(), state.typeStretch, 75f, 125f, 1f,
                        v -> Math.round(v) + "%")));

        var toggles = Flex.create(FlexDirection.INLINE).gap(18f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                ToggleSwitch.controlled(m.tyItalic(), state.typeItalic, state.typeItalic::set),
                ToggleSwitch.controlled(m.tyOpsz(), state.typeOpticalSizing, state.typeOpticalSizing::set),
                ToggleSwitch.controlled(m.tyHinting(), state.hinting, value -> {
                    state.hinting.set(value);
                    state.refreshText.run();
                }),
                ToggleSwitch.controlled(m.tyLcd(), state.lcd, value -> {
                    state.lcd.set(value);
                    state.refreshText.run();
                }));

        return GalleryComponents.surfaceCard(
                Flex.create(FlexDirection.BLOCK).gap(14f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        GalleryComponents.sectionHeader(m.tyPlayTitle(), m.tyPlayHelp(), headerTrailing),
                        specimenBox,
                        GalleryComponents.fieldLabel(m.tySampleLabel()),
                        state.vertical() ? Box.create().width(38f).child(input) : input,
                        sliders, toggles));
    }

    /// Rich text paragraph demonstrating OpenType feature switches, inline clickable spans, decorations, and emoji.
    private static Widget richTextCard(GalleryState state) {
        var m = state.messages();
        var switches = Flex.create(FlexDirection.INLINE).gap(18f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                ToggleSwitch.controlled("calt", state.otCalt, state.otCalt::set),
                ToggleSwitch.controlled("liga", state.otLiga, state.otLiga::set),
                ToggleSwitch.controlled("tnum", state.otTnum, state.otTnum::set));

        var rich = RichTextWidget.bind(() -> List.of(
                TextSpan.builder(m.tyRichLead() + "   ").fontSize(20f).fontWeight(700).build(),
                TextSpan.builder(m.tyRichTag()).fontSlant(FontSlant.ITALIC).fontSize(13f)
                        .background(Color.argb8(0xffdceafe)).foreground(Color.argb8(0xff14345a))
                        .onClick(() -> state.notifyUser(m.tyRichTagClicked())).build(),
                TextSpan.of("   \ud83d\udc68\u200d\ud83d\udc69\u200d\ud83d\udc67\u200d\ud83d\udc66   "
                        + "\ud83d\udc4d\ud83c\udffd   1\ufe0f\u20e3   \u2764\ufe0e   \u2764\ufe0f\n"),
                TextSpan.builder("a -> b  =>  !==  <=  >=   0123456789   office fi fl\n")
                        .fontFamily("Cascadia Code", "JetBrains Mono", "Fira Code", "monospace")
                        .fontFeatures(feature("calt", state.otCalt.get()),
                                feature("liga", state.otLiga.get()),
                                feature("tnum", state.otTnum.get())).build(),
                TextSpan.builder(m.tyRichPangram() + " — gjpqy").decoration(TextDecoration.UNDERLINE).build(),
                TextSpan.of("   " + m.tyRichBody())))
                .textAlign(TextAlign.JUSTIFY);

        var decorations = Flex.create(FlexDirection.INLINE).gap(18f).children(
                GalleryComponents.text(m.tyUnderline(), 13f, 400, false).decoration(TextDecoration.UNDERLINE),
                GalleryComponents.text(m.tyStrike(), 13f, 400, false).decoration(TextDecoration.STRIKETHROUGH),
                GalleryComponents.text(m.tyWavy(), 13f, 400, false)
                        .decoration(TextDecoration.WAVY_UNDERLINE.withColor(Color.argb8(0xffd94b43))));

        var truncation = Flex.create(FlexDirection.BLOCK).gap(6f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                GalleryComponents.text(m.tyEllipsis1(), 12.5f, 400, true).maxLines(1).overflow(TextOverflow.ELLIPSIS),
                GalleryComponents.text(m.tyEllipsis2(), 12.5f, 400, true).maxLines(2).overflow(TextOverflow.ELLIPSIS));

        return GalleryComponents.surfaceCard(
                Flex.create(FlexDirection.BLOCK).gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        GalleryComponents.sectionHeader(m.tyRichTitle(), m.tyRichHelp(), switches),
                        GalleryComponents.subtlePanel(rich),
                        decorations,
                        GalleryComponents.divider(state.vertical()),
                        truncation));
    }

    /// Global script specimens pinned to explicit WritingMode and TextDirection scopes plus UI language switcher.
    private static Widget globalScriptsCard(GalleryState state, Consumer<@Nullable Locale> selectLocale,
                                            Supplier<Boolean> isAutoLocale) {
        var m = state.messages();
        var japanese = GalleryComponents.subtlePanel(
                Flex.create(FlexDirection.BLOCK).gap(8f).crossAxisAlignment(CrossAxisAlignment.START).children(
                        GalleryComponents.fieldLabel(m.tyScriptJa()),
                        new EnvironmentProvider(
                                Environment.empty().with(Environment.LOCALE, Locale.JAPANESE)
                                        .with(Environment.WRITING_MODE, WritingMode.VERTICAL_RL)
                                        .with(Environment.TEXT_DIRECTION, TextDirection.LTR),
                                RichTextWidget.of(
                                        TextSpan.builder("2026").combineUpright(true).build(),
                                        TextSpan.of("\u5e74"),
                                        TextSpan.builder("12").combineUpright(true).build(),
                                        TextSpan.of("\u6708  "),
                                        TextSpan.ruby("\u6f22\u5b57", "\u304b\u3093\u3058"))
                                        .fixedSize(72f, 118f))));

        var mongolian = GalleryComponents.subtlePanel(
                Flex.create(FlexDirection.BLOCK).gap(8f).crossAxisAlignment(CrossAxisAlignment.START).children(
                        GalleryComponents.fieldLabel(m.tyScriptMn()),
                        new EnvironmentProvider(
                                Environment.empty().with(Environment.LOCALE, Locale.forLanguageTag("mn-Mong"))
                                        .with(Environment.WRITING_MODE, WritingMode.VERTICAL_LR)
                                        .with(Environment.TEXT_DIRECTION, TextDirection.LTR),
                                TextWidget.of(m.tyMnSample()).fixedSize(82f, 118f))));

        var arabic = GalleryComponents.subtlePanel(
                Flex.create(FlexDirection.BLOCK).gap(8f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        GalleryComponents.fieldLabel(m.tyScriptAr()),
                        new EnvironmentProvider(
                                Environment.empty().with(Environment.LOCALE, Locale.forLanguageTag("ar"))
                                        .with(Environment.WRITING_MODE, WritingMode.HORIZONTAL_TB)
                                        .with(Environment.TEXT_DIRECTION, TextDirection.RTL),
                                GalleryComponents.text(m.tyArSample(), 14f, 400, false).maxLines(4))));

        var hyphenText = GalleryComponents.text(m.tyHyphenSample(), 13f, 400, false).hyphens(Hyphens.AUTO);
        var hyphenPanel = GalleryComponents.subtlePanel(
                Flex.create(FlexDirection.BLOCK).gap(8f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        GalleryComponents.fieldLabel(m.tyScriptHyphen()),
                        new EnvironmentProvider(
                                Environment.empty().with(Environment.LOCALE, Locale.ENGLISH)
                                        .with(Environment.WRITING_MODE, WritingMode.HORIZONTAL_TB)
                                        .with(Environment.TEXT_DIRECTION, TextDirection.LTR),
                                new ResizableColumn(state, hyphenText)),
                        GalleryComponents.sliderRow(m.tyHyphenWidth(), state.hyphenColumnWidth, 130f, 300f, 5f,
                                v -> Math.round(v) + " px")));

        var grid = Flex.create(FlexDirection.INLINE).gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                FlexItem.grow(1).applyTo(japanese),
                FlexItem.grow(1).applyTo(mongolian),
                FlexItem.grow(1).applyTo(arabic),
                FlexItem.grow(1).applyTo(hyphenPanel));

        var langStrip = Flex.create(FlexDirection.INLINE).gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                GalleryComponents.fieldLabel(m.tyUiLang()),
                new GalleryComponents.FilterChip(Signal.computed(isAutoLocale), m.menuAutomatic(),
                        () -> selectLocale.accept(null)),
                langChip(state, isAutoLocale, "en", "English", () -> selectLocale.accept(Locale.ENGLISH)),
                langChip(state, isAutoLocale, "zh-CN", "简体中文", () -> selectLocale.accept(Locale.SIMPLIFIED_CHINESE)),
                langChip(state, isAutoLocale, "ja", "日本語", () -> selectLocale.accept(Locale.JAPANESE)),
                langChip(state, isAutoLocale, "ar", "العربية", () -> selectLocale.accept(Locale.forLanguageTag("ar"))),
                langChip(state, isAutoLocale, "mn-Mong", "ᠮᠣᠩᠭᠣᠯ",
                        () -> selectLocale.accept(Locale.forLanguageTag("mn-Mong"))));

        return GalleryComponents.surfaceCard(
                Flex.create(FlexDirection.BLOCK).gap(14f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        GalleryComponents.sectionHeader(m.tyGlobalTitle(), m.tyGlobalHelp(), null),
                        grid,
                        GalleryComponents.divider(state.vertical()),
                        langStrip));
    }

    /// Creates a language selector chip bound to explicit manual locale selection.
    private static Widget langChip(GalleryState state, Supplier<Boolean> isAutoLocale, String tag, String label,
                                   Runnable action) {
        return new GalleryComponents.FilterChip(
                Signal.computed(() -> !isAutoLocale.get() && state.locale.get().toLanguageTag().equals(tag)),
                label, action);
    }

    /// Builds an OpenType feature switch for the rich text preview.
    private static FontFeature feature(String tag, boolean enabled) {
        return new FontFeature(TableTag.of(tag), enabled ? 1 : 0);
    }

    /// Wrapper constraining the hyphenation sample column width dynamically from the slider signal.
    @NotNullByDefault
    private static final class ResizableColumn extends cloud.oruto.core.component.ContainerWidget {
        /// Shared typography playground state.
        private final GalleryState state;
        /// Hyphenated text child.
        private final Widget child;

        /// Wraps the text node with a reactive inline width.
        ResizableColumn(GalleryState state, Widget child) {
            this.state = state;
            this.child = child;
            children(child);
        }

        /// Re-measures when the column width slider moves.
        @Override
        protected void onMount() {
            watchLayout(state.hyphenColumnWidth::get);
        }

        /// Clamps the text block to the user-selected width.
        @Override
        public cloud.oruto.core.layout.LayoutMetrics measure(cloud.oruto.core.layout.LayoutContext cx,
                                                             cloud.oruto.core.layout.BoxConstraints limits) {
            float targetW = Math.min(limits.maxWidth(), state.hyphenColumnWidth.peek());
            var m = cx.layout(child, new cloud.oruto.core.layout.BoxConstraints(
                    0f, Math.max(40f, targetW), 0f, limits.maxHeight()), false);
            cx.place(child, 0f, 0f);
            var size = limits.constrain(new cloud.oruto.base.geometry.Size(m.width(), m.height()));
            return new cloud.oruto.core.layout.LayoutMetrics(size.width(), size.height(),
                    m.alphabeticBaseline(), m.centralBaseline());
        }
    }
}
