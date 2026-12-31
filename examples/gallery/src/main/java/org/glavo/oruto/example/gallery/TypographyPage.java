package org.glavo.oruto.example.gallery;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.animation.Easing;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.style.TweenTransition;
import org.glavo.oruto.core.widgets.AdaptivePair;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.EnvironmentScope;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.ResponsiveGrid;
import org.glavo.oruto.core.widgets.RichText;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.TextSpan;
import org.glavo.oruto.font.TableTag;
import org.glavo.oruto.scene.GlyphHintingMode;
import org.glavo.oruto.text.FontFeature;
import org.glavo.oruto.text.FontSlant;
import org.glavo.oruto.text.Hyphens;
import org.glavo.oruto.text.TextAlign;
import org.glavo.oruto.text.TextDecoration;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.TextOverflow;
import org.glavo.oruto.text.WritingMode;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.ControlStyle;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.FormField;
import org.glavo.oruto.widgets.SegmentOption;
import org.glavo.oruto.widgets.SegmentedControl;
import org.glavo.oruto.widgets.Slider;
import org.glavo.oruto.widgets.TextField;
import org.glavo.oruto.widgets.ToggleSwitch;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Dedicated typography laboratory showcasing variable axes, hinting, OpenType features, emoji, and 4 writing modes.
@NotNullByDefault
final class TypographyPage {
    /// Utility container only.
    private TypographyPage() {}

    /// Builds a labeled standard slider bound to a float signal with a live formatted readout.
    private static WidgetSpec sliderField(GalleryState state, String label, Signal<Float> value,
                                          float min, float max, float step, Function<Float, String> format) {
        var slider = Slider.controlled(min, max, step,
                Signal.computedDouble(() -> value.get().doubleValue()),
                next -> value.set((float) next))
                .showValueBubble(true)
                .formatValue(v -> format.apply((float) v));
        return FormField.of(label, slider)
                .trailing(GalleryComponents.boundText(state.theme, () -> format.apply(value.get()), 12, 600, true));
    }

    /// Builds the Typography & i18n room.
    static WidgetSpec build(GalleryState state, Consumer<@Nullable Locale> selectLocale,
                            Supplier<Boolean> isAutoLocale, Consumer<String> selectUiFont,
                            ReadableSignal<@Nullable Widget> activeFontPicker, FontPicker.Opener openFontPicker,
                            Runnable onLoadFontFile) {
        var m = state.messages();
        return Flex.block(
                GalleryComponents.pageHeader(state.theme, m.tyTitle(), m.tySubtitle(), null),
                variableFontCard(state, activeFontPicker, openFontPicker, onLoadFontFile),
                richTextCard(state),
                globalScriptsCard(state, selectLocale, isAutoLocale, selectUiFont, activeFontPicker, openFontPicker))
                .gap(14f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH);
    }

    /// Interactive variable font specimen integrated with localized hinting mode and rasterizer controls.
    private static WidgetSpec variableFontCard(GalleryState state, ReadableSignal<@Nullable Widget> activeFontPicker,
                                               FontPicker.Opener openFontPicker, Runnable onLoadFontFile) {
        var m = state.messages();
        var field = TextField.controlled(state.typeHeadline, state.typeHeadline::set)
                .clearable(true)
                .inputTestTag("typography.headline");

        WidgetSpec specimenPicker = () -> FontPicker.trigger(state, FontPicker.Mode.SPECIMEN, state.specimenFontFamily,
                state::specimenFontDisplayLabel, activeFontPicker, state.specimenFontFamily::set, openFontPicker);
        var headerTrailing = Flex.inline(
                state.vertical() ? specimenPicker : Box.of(specimenPicker).width(210f),
                ActionButton.of(m.fontLoadFile(), onLoadFontFile)
                        .size(ControlSize.S).variant(ControlVariant.ACCENT).controlStyle(ControlStyle.OUTLINE),
                ActionButton.of(m.reset(), () -> state.specimenFontFamily.set(""))
                        .size(ControlSize.S).variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.QUIET))
                .gap(8f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER);

        var specimenText = Text.of(Signal.computed(() -> state.typeHeadline.get().isBlank()
                ? m.tyDefaultHeadline() : state.typeHeadline.get()))
                .maxLines(2)
                .overflow(TextOverflow.ELLIPSIS)
                .fontWeight(Signal.computedFloat(state.typeWeight::get))
                .fontSize(Signal.computedFloat(state.typeSize::get))
                .color(Signal.computed(() -> state.theme.get().palette().textPrimary()));
        WidgetSpec styledSpecimen = () -> {
            var widget = specimenText.materialize();
            widget.style(s -> s
                    .transition(StyleKey.FONT_WEIGHT, new TweenTransition(120_000_000L, Easing.LINEAR))
                    .bind(StyleKey.FONT_FAMILY, () -> DemoFonts.specimenFamilyStack(state.specimenFontFamily.get()))
                    .bind(StyleKey.FONT_WEIGHT, state.typeWeight::get)
                    .bind(StyleKey.FONT_SIZE, state.typeSize::get)
                    .bind(StyleKey.FONT_STRETCH, state.typeStretch::get)
                    .bind(StyleKey.FONT_SLANT, () -> state.typeItalic.get() ? FontSlant.ITALIC : FontSlant.NORMAL)
                    .bind(StyleKey.FONT_OPTICAL_SIZING, state.typeOpticalSizing::get)
                    .bind(StyleKey.FOREGROUND, () -> state.theme.get().palette().textPrimary()));
            return widget;
        };

        var specimenBox = GalleryComponents.subtlePanel(state.theme, styledSpecimen);
        if (!state.vertical()) specimenBox = specimenBox.height(92f);

        var sliders = ResponsiveGrid.of(200f,
                sliderField(state, m.tyWeight(), state.typeWeight, 100f, 900f, 10f,
                        v -> String.valueOf(Math.round(v))),
                sliderField(state, m.tySize(), state.typeSize, 14f, 44f, 1f,
                        v -> Math.round(v) + " px"),
                sliderField(state, m.tyStretch(), state.typeStretch, 75f, 125f, 1f,
                        v -> Math.round(v) + "%"))
                .gap(16f).uniformRowHeight(false);

        var toggles = Flex.inline(
                ToggleSwitch.controlled(m.tyItalic(), state.typeItalic, state.typeItalic::set),
                ToggleSwitch.controlled(m.tyOpsz(), state.typeOpticalSizing, state.typeOpticalSizing::set),
                ToggleSwitch.controlled(m.tyLcd(), state.lcd, value -> {
                    state.lcd.set(value);
                    state.refreshText.run();
                }))
                .gap(18f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER);

        var hinting = SegmentedControl.controlled(List.of(
                        SegmentOption.of(GlyphHintingMode.NONE, m.tyHintingNone()),
                        SegmentOption.of(GlyphHintingMode.AUTO_VERTICAL, m.tyHintingAuto()),
                        SegmentOption.of(GlyphHintingMode.NATIVE, m.tyHintingNative())),
                state.hinting, mode -> {
                    state.hinting.set(mode);
                    state.refreshText.run();
                })
                .size(ControlSize.S)
                .testTag("typography.hinting")
                .semanticName(m.tyHintingTitle());

        var samples = RichText.of(Signal.computed(() -> {
            var family = DemoFonts.specimenFamilyStack(state.specimenFontFamily.get());
            var rows = new ArrayList<TextSpan>();
            for (int size = 10; size <= 20; size += 2) {
                rows.add(TextSpan.builder(size + " px    Hinted type   Aa Ee gyp   0123456789" + (size < 20 ? "\n" : ""))
                        .fontFamily(family).fontSize(size).build());
            }
            return List.copyOf(rows);
        }));

        var hintingHeader = AdaptivePair.of(640f,
                GalleryComponents.fieldLabel(state.theme, m.tyHintingTitle()), hinting).gap(12f).weights(1f, 1.8f);

        return GalleryComponents.surfaceCard(
                Flex.block(
                        GalleryComponents.sectionHeader(state.theme, m.tyPlayTitle(), m.tyPlayHelp(), headerTrailing),
                        specimenBox,
                        FormField.of(m.tySampleLabel(), state.vertical() ? Box.of(field).width(38f) : field),
                        sliders,
                        toggles,
                        GalleryComponents.divider(state.vertical()),
                        hintingHeader,
                        GalleryComponents.subtlePanel(state.theme, samples))
                        .gap(14f)
                        .crossAxisAlignment(CrossAxisAlignment.STRETCH));
    }

    /// Rich text paragraph demonstrating OpenType feature switches, inline clickable spans, decorations, and emoji.
    private static WidgetSpec richTextCard(GalleryState state) {
        var m = state.messages();
        var switches = Flex.inline(
                ToggleSwitch.controlled("calt", state.otCalt, state.otCalt::set),
                ToggleSwitch.controlled("liga", state.otLiga, state.otLiga::set),
                ToggleSwitch.controlled("tnum", state.otTnum, state.otTnum::set))
                .gap(18f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER);

        var rich = RichText.of(Signal.computed(() -> List.of(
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
                TextSpan.of("   " + m.tyRichBody()))))
                .textAlign(TextAlign.JUSTIFY);

        var decorations = Flex.inline(
                GalleryComponents.text(state.theme, m.tyUnderline(), 13f, 400, false).decoration(TextDecoration.UNDERLINE),
                GalleryComponents.text(state.theme, m.tyStrike(), 13f, 400, false).decoration(TextDecoration.STRIKETHROUGH),
                GalleryComponents.text(state.theme, m.tyWavy(), 13f, 400, false)
                        .decoration(TextDecoration.WAVY_UNDERLINE.withColor(Color.argb8(0xffd94b43))))
                .gap(18f);

        var truncation = Flex.block(
                GalleryComponents.text(state.theme, m.tyEllipsis1(), 12.5f, 400, true).maxLines(1).overflow(TextOverflow.ELLIPSIS),
                GalleryComponents.text(state.theme, m.tyEllipsis2(), 12.5f, 400, true).maxLines(2).overflow(TextOverflow.ELLIPSIS))
                .gap(6f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH);

        return GalleryComponents.surfaceCard(
                Flex.block(
                        GalleryComponents.sectionHeader(state.theme, m.tyRichTitle(), m.tyRichHelp(), switches),
                        GalleryComponents.subtlePanel(state.theme, rich),
                        decorations,
                        GalleryComponents.divider(state.vertical()),
                        truncation)
                        .gap(12f)
                        .crossAxisAlignment(CrossAxisAlignment.STRETCH));
    }

    /// Global script specimens pinned to explicit WritingMode and TextDirection scopes plus language and UI font bar.
    private static WidgetSpec globalScriptsCard(GalleryState state, Consumer<@Nullable Locale> selectLocale,
                                                Supplier<Boolean> isAutoLocale, Consumer<String> selectUiFont,
                                                ReadableSignal<@Nullable Widget> activeFontPicker,
                                                FontPicker.Opener openFontPicker) {
        var m = state.messages();
        var japanese = GalleryComponents.subtlePanel(state.theme,
                Flex.block(
                        GalleryComponents.fieldLabel(state.theme, m.tyScriptJa()),
                        EnvironmentScope.with(Environment.LOCALE, Locale.JAPANESE,
                                EnvironmentScope.with(Environment.WRITING_MODE, WritingMode.VERTICAL_RL,
                                        EnvironmentScope.with(Environment.TEXT_DIRECTION, TextDirection.LTR,
                                                RichText.of(
                                                        TextSpan.builder("2026").combineUpright(true).build(),
                                                        TextSpan.of("\u5e74"),
                                                        TextSpan.builder("12").combineUpright(true).build(),
                                                        TextSpan.of("\u6708  "),
                                                        TextSpan.ruby("\u6f22\u5b57", "\u304b\u3093\u3058"))
                                                        .fixedSize(72f, 118f)))))
                        .gap(8f)
                        .crossAxisAlignment(CrossAxisAlignment.START));

        var mongolian = GalleryComponents.subtlePanel(state.theme,
                Flex.block(
                        GalleryComponents.fieldLabel(state.theme, m.tyScriptMn()),
                        EnvironmentScope.with(Environment.LOCALE, Locale.forLanguageTag("mn-Mong"),
                                EnvironmentScope.with(Environment.WRITING_MODE, WritingMode.VERTICAL_LR,
                                        EnvironmentScope.with(Environment.TEXT_DIRECTION, TextDirection.LTR,
                                                Text.of(m.tyMnSample()).fixedSize(82f, 118f)))))
                        .gap(8f)
                        .crossAxisAlignment(CrossAxisAlignment.START));

        var arabic = GalleryComponents.subtlePanel(state.theme,
                Flex.block(
                        GalleryComponents.fieldLabel(state.theme, m.tyScriptAr()),
                        EnvironmentScope.with(Environment.LOCALE, Locale.forLanguageTag("ar"),
                                EnvironmentScope.with(Environment.WRITING_MODE, WritingMode.HORIZONTAL_TB,
                                        EnvironmentScope.with(Environment.TEXT_DIRECTION, TextDirection.RTL,
                                                GalleryComponents.text(state.theme, m.tyArSample(), 14f, 400, false).maxLines(4)))))
                        .gap(8f)
                        .crossAxisAlignment(CrossAxisAlignment.STRETCH));

        var hyphenText = GalleryComponents.text(state.theme, m.tyHyphenSample(), 13f, 400, false).hyphens(Hyphens.AUTO);
        WidgetSpec resizableHyphen = () -> new ResizableColumn(state, hyphenText.materialize());
        var hyphenPanel = GalleryComponents.subtlePanel(state.theme,
                Flex.block(
                        GalleryComponents.fieldLabel(state.theme, m.tyScriptHyphen()),
                        EnvironmentScope.with(Environment.LOCALE, Locale.ENGLISH,
                                EnvironmentScope.with(Environment.WRITING_MODE, WritingMode.HORIZONTAL_TB,
                                        EnvironmentScope.with(Environment.TEXT_DIRECTION, TextDirection.LTR,
                                                resizableHyphen))),
                        sliderField(state, m.tyHyphenWidth(), state.hyphenColumnWidth, 130f, 300f, 5f,
                                v -> Math.round(v) + " px"))
                        .gap(8f)
                        .crossAxisAlignment(CrossAxisAlignment.STRETCH));

        var grid = ResponsiveGrid.of(210f, japanese, mongolian, arabic, hyphenPanel)
                .gap(12f).uniformRowHeight(false);

        WidgetSpec uiFontPicker = () -> FontPicker.trigger(state, FontPicker.Mode.UI, state.uiFontFamily,
                state::uiFontDisplayLabel, activeFontPicker, selectUiFont, openFontPicker);
        var choicesList = List.<WidgetSpec>of(
                GalleryComponents.selectableTag(Signal.computed(isAutoLocale), m.menuAutomatic(),
                        () -> selectLocale.accept(null)).testTag("typography.language.auto"),
                langTag(state, isAutoLocale, "en", "English", () -> selectLocale.accept(Locale.ENGLISH)),
                langTag(state, isAutoLocale, "zh-CN", "简体中文", () -> selectLocale.accept(Locale.SIMPLIFIED_CHINESE)),
                langTag(state, isAutoLocale, "ja", "日本語", () -> selectLocale.accept(Locale.JAPANESE)),
                langTag(state, isAutoLocale, "ar", "العربية", () -> selectLocale.accept(Locale.forLanguageTag("ar"))),
                langTag(state, isAutoLocale, "mn-Mong", "ᠮᠣᠩᠭᠣᠯ",
                        () -> selectLocale.accept(Locale.forLanguageTag("mn-Mong"))));
        WidgetSpec langTags = () -> new LanguageChoices(choicesList.stream().map(WidgetSpec::materialize).toArray(Widget[]::new));
        var langStrip = AdaptivePair.of(740f,
                GalleryComponents.studioField(state.theme, m.tyUiLang(), langTags),
                GalleryComponents.studioField(state.theme, m.tyUiFont(), uiFontPicker)).gap(16f).weights(2.6f, 1f);

        return GalleryComponents.surfaceCard(
                Flex.block(
                        GalleryComponents.sectionHeader(state.theme, m.tyGlobalTitle(), m.tyGlobalHelp(), null),
                        grid,
                        GalleryComponents.divider(state.vertical()),
                        langStrip)
                        .gap(14f)
                        .crossAxisAlignment(CrossAxisAlignment.STRETCH));
    }

    /// Creates a language selector tag bound to explicit manual locale selection.
    private static WidgetSpec langTag(GalleryState state, Supplier<Boolean> isAutoLocale, String tag, String label,
                                      Runnable action) {
        return GalleryComponents.selectableTag(
                Signal.computed(() -> !isAutoLocale.get() && state.locale.get().toLanguageTag().equals(tag)),
                label, action).testTag("typography.language." + tag);
    }

    /// Wraps whole language chips along the current writing direction.
    @NotNullByDefault
    private static final class LanguageChoices extends ContainerWidget {
        /// Separation between adjacent chips and between lines.
        private static final float GAP = 6f;

        /// Keeps the reading and keyboard traversal order of the choices.
        LanguageChoices(Widget... choices) {
            children(choices);
        }

        /// Measures every chip against a full line, including space for its selected marker.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            var mode = cx.writingMode();
            var loose = limits.loosen();
            int count = children().size();
            float[] inline = new float[count];
            float[] block = new float[count];
            float cursor = 0f, lineStart = 0f, lineHeight = 0f, widest = 0f;
            for (int i = 0; i < count; i++) {
                var item = cx.layout(children().get(i), loose);
                if (cursor > 0f && cursor + GAP + item.inlineSize(mode) > limits.maxInline(mode)) {
                    lineStart += lineHeight + GAP;
                    cursor = lineHeight = 0f;
                }
                inline[i] = cursor == 0f ? 0f : cursor + GAP;
                block[i] = lineStart;
                cursor = inline[i] + item.inlineSize(mode);
                widest = Math.max(widest, cursor);
                lineHeight = Math.max(lineHeight, item.blockSize(mode));
            }

            float extent = lineStart + lineHeight;
            boolean vertical = mode.isVertical();
            var size = limits.constrain(vertical ? new Size(extent, widest) : new Size(widest, extent));
            boolean reverseX = vertical ? mode == WritingMode.VERTICAL_RL
                    : environment().get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
            for (int i = 0; i < count; i++) {
                var child = children().get(i);
                float x = vertical ? block[i] : inline[i];
                if (reverseX) x = size.width() - x - cx.metrics(child).width();
                cx.place(child, x, vertical ? inline[i] : block[i]);
            }
            return LayoutMetrics.of(size.width(), size.height());
        }
    }

    /// Builds an OpenType feature switch for the rich text preview.
    private static FontFeature feature(String tag, boolean enabled) {
        return new FontFeature(TableTag.of(tag), enabled ? 1 : 0);
    }

    /// Wrapper constraining the hyphenation sample column width dynamically from the slider signal.
    @NotNullByDefault
    private static final class ResizableColumn extends ContainerWidget {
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
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            float targetW = Math.min(limits.maxWidth(), state.hyphenColumnWidth.peek());
            var m = cx.layout(child, new BoxConstraints(
                    0f, Math.max(40f, targetW), 0f, limits.maxHeight()), false);
            cx.place(child, 0f, 0f);
            var size = limits.constrain(new Size(m.width(), m.height()));
            return new LayoutMetrics(size.width(), size.height(),
                    m.alphabeticBaseline(), m.centralBaseline());
        }
    }
}
