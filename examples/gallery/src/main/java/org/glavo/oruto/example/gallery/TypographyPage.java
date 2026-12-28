package org.glavo.oruto.example.gallery;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.animation.Easing;
import org.glavo.oruto.core.component.EnvironmentProvider;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.style.TweenTransition;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexItem;
import org.glavo.oruto.core.widgets.RichTextWidget;
import org.glavo.oruto.core.widgets.TextSpan;
import org.glavo.oruto.core.widgets.TextWidget;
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
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.FormField;
import org.glavo.oruto.widgets.Slider;
import org.glavo.oruto.widgets.ToggleSwitch;
import org.glavo.oruto.widgets.theme.ControlSize;
import org.glavo.oruto.widgets.theme.ControlStyle;
import org.glavo.oruto.widgets.theme.ControlVariant;
import org.glavo.oruto.widgets.theme.Theme;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Dedicated typography laboratory showcasing variable axes, OpenType features, emoji, RTL, and vertical scripts.
@NotNullByDefault
final class TypographyPage {
    /// Builds a labeled standard slider bound to a float signal with a live formatted readout.
    private static Widget sliderField(String label, Signal<Float> value, float min, float max, float step,
                                      Function<Float, String> format) {
        var slider = Slider.controlled(min, max, step, Signal.computed(() -> value.get().doubleValue()),
                next -> value.set(next.floatValue())).showValueBubble(true).formatValue(v -> format.apply((float) v));
        return FormField.of(label, slider)
                .trailing(GalleryComponents.boundText(() -> format.apply(value.get()), 12, 600, true));
    }
    /// Utility container only.
    private TypographyPage() {}

    /// Builds the Typography & i18n page.
    static Widget build(GalleryState state, Consumer<@Nullable Locale> selectLocale,
                        Supplier<Boolean> isAutoLocale, Consumer<String> selectUiFont,
                        ReadableSignal<@Nullable Widget> activeFontPicker, FontPicker.Opener openFontPicker,
                        Runnable onLoadFontFile) {
        var m = state.messages();
        return Flex.create(FlexDirection.BLOCK).gap(14f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                GalleryComponents.pageHeader(m.tyTitle(), null, null),
                variableFontCard(state, activeFontPicker, openFontPicker, onLoadFontFile),
                hintingCard(state),
                richTextCard(state),
                globalScriptsCard(state, selectLocale, isAutoLocale, selectUiFont, activeFontPicker, openFontPicker));
    }

    /// Interactive variable font specimen with integrated font picker, local loader, axes, and rasterizer toggles.
    private static Widget variableFontCard(GalleryState state, ReadableSignal<@Nullable Widget> activeFontPicker,
                                           FontPicker.Opener openFontPicker, Runnable onLoadFontFile) {
        var m = state.messages();
        var input = GalleryComponents.styledInput(
                TextInput.controlled(state.typeHeadline, state.typeHeadline::set));
        input.testTag("typography.headline");

        var specimenPicker = FontPicker.trigger(state, FontPicker.Mode.SPECIMEN, state.specimenFontFamily,
                state::specimenFontDisplayLabel, activeFontPicker, state.specimenFontFamily::set, openFontPicker);
        var headerTrailing = Flex.create(FlexDirection.INLINE).gap(8f)
                .crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                        state.vertical() ? specimenPicker : Box.create().width(210f).child(specimenPicker),
                        ActionButton.of(m.fontLoadFile(), onLoadFontFile)
                                .size(ControlSize.S).variant(ControlVariant.ACCENT).controlStyle(ControlStyle.OUTLINE),
                        ActionButton.of(m.reset(), () -> state.specimenFontFamily.set(""))
                                .size(ControlSize.S).variant(ControlVariant.SECONDARY).controlStyle(ControlStyle.QUIET));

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
                FlexItem.grow(1).applyTo(sliderField(m.tyWeight(), state.typeWeight, 100f, 900f, 10f,
                        v -> String.valueOf(Math.round(v)))),
                FlexItem.grow(1).applyTo(sliderField(m.tySize(), state.typeSize, 14f, 44f, 1f,
                        v -> Math.round(v) + " px")),
                FlexItem.grow(1).applyTo(sliderField(m.tyStretch(), state.typeStretch, 75f, 125f, 1f,
                        v -> Math.round(v) + "%")));

        var toggles = Flex.create(FlexDirection.INLINE).gap(18f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                ToggleSwitch.controlled(m.tyItalic(), state.typeItalic, state.typeItalic::set),
                ToggleSwitch.controlled(m.tyOpsz(), state.typeOpticalSizing, state.typeOpticalSizing::set),
                ToggleSwitch.controlled(m.tyLcd(), state.lcd, value -> {
                    state.lcd.set(value);
                    state.refreshText.run();
                }));

        return GalleryComponents.surfaceCard(
                Flex.create(FlexDirection.BLOCK).gap(14f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        GalleryComponents.sectionHeader(m.tyPlayTitle(), null, headerTrailing),
                        specimenBox,
                        GalleryComponents.fieldLabel(m.tySampleLabel()),
                        state.vertical() ? Box.create().width(38f).child(input) : input,
                        sliders, toggles));
    }

    /// Shows the active session policy on the selected specimen family at small sizes.
    private static Widget hintingCard(GalleryState state) {
        var modes = Flex.create(FlexDirection.INLINE).gap(8f).children(
                modeChip(state, GlyphHintingMode.NONE, "None"),
                modeChip(state, GlyphHintingMode.AUTO_VERTICAL, "Auto Vertical"),
                modeChip(state, GlyphHintingMode.NATIVE, "Native TrueType v40"));
        var samples = RichTextWidget.bind(() -> {
            var family = DemoFonts.specimenFamilyStack(state.specimenFontFamily.get());
            var rows = new java.util.ArrayList<TextSpan>();
            for (int size = 10; size <= 20; size += 2) {
                rows.add(TextSpan.builder(size + " px    Hinted type   Aa Ee gyp   0123456789" + (size < 20 ? "\n" : ""))
                        .fontFamily(family).fontSize(size).build());
            }
            return List.copyOf(rows);
        });
        return GalleryComponents.surfaceCard(Flex.create(FlexDirection.BLOCK).gap(12f)
                .crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        GalleryComponents.fieldLabel("Hinting Mode"), modes, GalleryComponents.subtlePanel(samples)));
    }

    /// Refreshes the presenter whenever the selected chip changes.
    private static Widget modeChip(GalleryState state, GlyphHintingMode mode, String label) {
        return new GalleryComponents.FilterChip(Signal.computed(() -> state.hinting.get() == mode), label, () -> {
            state.hinting.set(mode);
            state.refreshText.run();
        });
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
                        GalleryComponents.sectionHeader(m.tyRichTitle(), null, switches),
                        GalleryComponents.subtlePanel(rich),
                        decorations,
                        GalleryComponents.divider(state.vertical()),
                        truncation));
    }

    /// Global script specimens pinned to explicit WritingMode and TextDirection scopes plus language and UI font bar.
    private static Widget globalScriptsCard(GalleryState state, Consumer<@Nullable Locale> selectLocale,
                                            Supplier<Boolean> isAutoLocale, Consumer<String> selectUiFont,
                                            ReadableSignal<@Nullable Widget> activeFontPicker,
                                            FontPicker.Opener openFontPicker) {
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
                        sliderField(m.tyHyphenWidth(), state.hyphenColumnWidth, 130f, 300f, 5f,
                                v -> Math.round(v) + " px")));

        var grid = Flex.create(FlexDirection.INLINE).gap(12f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                FlexItem.grow(1).applyTo(japanese),
                FlexItem.grow(1).applyTo(mongolian),
                FlexItem.grow(1).applyTo(arabic),
                FlexItem.grow(1).applyTo(hyphenPanel));

        var uiFontPicker = FontPicker.trigger(state, FontPicker.Mode.UI, state.uiFontFamily,
                state::uiFontDisplayLabel, activeFontPicker, selectUiFont, openFontPicker);
        var langStrip = Flex.create(FlexDirection.INLINE).gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER).children(
                GalleryComponents.fieldLabel(m.tyUiLang()),
                new GalleryComponents.FilterChip(Signal.computed(isAutoLocale), m.menuAutomatic(),
                        () -> selectLocale.accept(null)),
                langChip(state, isAutoLocale, "en", "English", () -> selectLocale.accept(Locale.ENGLISH)),
                langChip(state, isAutoLocale, "zh-CN", "简体中文", () -> selectLocale.accept(Locale.SIMPLIFIED_CHINESE)),
                langChip(state, isAutoLocale, "ja", "日本語", () -> selectLocale.accept(Locale.JAPANESE)),
                langChip(state, isAutoLocale, "ar", "العربية", () -> selectLocale.accept(Locale.forLanguageTag("ar"))),
                langChip(state, isAutoLocale, "mn-Mong", "ᠮᠣᠩᠭᠣᠯ",
                        () -> selectLocale.accept(Locale.forLanguageTag("mn-Mong"))),
                FlexItem.grow(1).applyTo(Box.create()),
                GalleryComponents.fieldLabel(m.tyUiFont()),
                state.vertical() ? uiFontPicker : Box.create().width(196f).child(uiFontPicker));

        return GalleryComponents.surfaceCard(
                Flex.create(FlexDirection.BLOCK).gap(14f).crossAxisAlignment(CrossAxisAlignment.STRETCH).children(
                        GalleryComponents.sectionHeader(m.tyGlobalTitle(), null, null),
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
    private static final class ResizableColumn extends org.glavo.oruto.core.component.ContainerWidget {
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
        public org.glavo.oruto.core.layout.LayoutMetrics measure(org.glavo.oruto.core.layout.LayoutContext cx,
                                                             org.glavo.oruto.core.layout.BoxConstraints limits) {
            float targetW = Math.min(limits.maxWidth(), state.hyphenColumnWidth.peek());
            var m = cx.layout(child, new org.glavo.oruto.core.layout.BoxConstraints(
                    0f, Math.max(40f, targetW), 0f, limits.maxHeight()), false);
            cx.place(child, 0f, 0f);
            var size = limits.constrain(new org.glavo.oruto.base.geometry.Size(m.width(), m.height()));
            return new org.glavo.oruto.core.layout.LayoutMetrics(size.width(), size.height(),
                    m.alphabeticBaseline(), m.centralBaseline());
        }
    }
}
