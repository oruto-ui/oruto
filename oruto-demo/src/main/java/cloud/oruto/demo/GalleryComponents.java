package cloud.oruto.demo;

import cloud.oruto.base.color.Color;
import cloud.oruto.base.geometry.Affine;
import cloud.oruto.base.geometry.CornerRadii;
import cloud.oruto.base.geometry.Rect;
import cloud.oruto.base.geometry.RoundedRect;
import cloud.oruto.base.geometry.Size;
import cloud.oruto.base.reactive.ReadableSignal;
import cloud.oruto.base.reactive.Signal;
import cloud.oruto.core.DirtyDomain;
import cloud.oruto.core.component.BuildContext;
import cloud.oruto.core.component.Component;
import cloud.oruto.core.component.Widget;
import cloud.oruto.core.control.Button;
import cloud.oruto.core.control.ControlSkin;
import cloud.oruto.core.control.TextInput;
import cloud.oruto.core.environment.Environment;
import cloud.oruto.core.focus.FocusTarget;
import cloud.oruto.core.input.EventPhase;
import cloud.oruto.core.input.KeyAction;
import cloud.oruto.core.input.KeyEvent;
import cloud.oruto.core.input.PointerAction;
import cloud.oruto.core.input.PointerEvent;
import cloud.oruto.core.input.RoutedEventContext;
import cloud.oruto.core.layout.BoxConstraints;
import cloud.oruto.core.layout.IntrinsicKind;
import cloud.oruto.core.layout.LayoutContext;
import cloud.oruto.core.layout.LayoutMetrics;
import cloud.oruto.core.scene.OverlayPainter;
import cloud.oruto.core.semantics.SemanticRole;
import cloud.oruto.core.style.PseudoState;
import cloud.oruto.core.style.StyleBuilder;
import cloud.oruto.core.style.StyleKey;
import cloud.oruto.core.style.StyleSheet;
import cloud.oruto.core.widgets.Box;
import cloud.oruto.core.widgets.CrossAxisAlignment;
import cloud.oruto.core.widgets.Flex;
import cloud.oruto.core.widgets.FlexDirection;
import cloud.oruto.core.widgets.FlexItem;
import cloud.oruto.core.widgets.Row;
import cloud.oruto.core.widgets.TextWidget;
import cloud.oruto.font.VariationSetting;
import cloud.oruto.scene.Brush;
import cloud.oruto.scene.Canvas;
import cloud.oruto.spi.surface.CursorShape;
import cloud.oruto.text.FontFallbackChain;
import cloud.oruto.text.TextAlign;
import cloud.oruto.text.TextDirection;
import cloud.oruto.text.TextLayoutConstraints;
import cloud.oruto.text.TextLayoutEngine;
import cloud.oruto.text.TextLayoutResult;
import cloud.oruto.text.TextParagraph;
import cloud.oruto.text.TextStyle;
import cloud.oruto.widgets.theme.ControlSize;
import cloud.oruto.widgets.theme.Theme;
import cloud.oruto.widgets.theme.ThemeAppearance;
import cloud.oruto.widgets.theme.ThemePalette;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Adobe Spectrum 2 design primitives shared across every Oruto Gallery page.
@NotNullByDefault
final class GalleryComponents {
    /// Semantic color intent for pills, badges, and KPI readouts.
    enum Tone {
        /// Neutral muted gray.
        NEUTRAL,
        /// Primary Spectrum accent blue.
        ACCENT,
        /// Informational blue.
        INFORMATIVE,
        /// Positive success green.
        POSITIVE,
        /// Warning amber.
        NOTICE,
        /// Negative error red.
        NEGATIVE
    }

    /// Utility container only.
    private GalleryComponents() {}

    /// Builds an open-canvas Spectrum 2 page header with display title, optional subtitle, and optional trailing control.
    static Widget pageHeader(String title, @Nullable String subtitle, @Nullable Widget trailing) {
        var heading = text(title, 22f, 700, false).maxLines(1);
        var textCol = Flex.create(FlexDirection.BLOCK).gap(3f).crossAxisAlignment(CrossAxisAlignment.START);
        if (subtitle == null || subtitle.isEmpty()) {
            textCol.children(heading);
        } else {
            textCol.children(heading, text(subtitle, 13f, 400, true).maxLines(2));
        }
        return trailing == null ? textCol
                : Flex.create(FlexDirection.INLINE).gap(16f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(FlexItem.grow(1).applyTo(textCol), trailing);
    }

    /// Creates a flat Spectrum 2 primary container card with 1px hairline border.
    static Box surfaceCard(Widget content) {
        var box = Box.create().child(content);
        box.style(s -> s
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(box.environment()).palette().surface()))
                .bind(StyleKey.FOREGROUND, () -> Theme.from(box.environment()).palette().textPrimary())
                .borderWidth(1f)
                .bind(StyleKey.BORDER_COLOR, () -> {
                    var theme = Theme.from(box.environment());
                    return theme.appearance() == ThemeAppearance.HIGH_CONTRAST
                            ? theme.palette().border() : theme.palette().borderSubtle();
                })
                .pseudo(PseudoState.FOCUS_WITHIN, focused -> focused.bind(StyleKey.BORDER_COLOR,
                        () -> Theme.from(box.environment()).palette().accent()))
                .rounded(12f)
                .paddingInline(18f)
                .paddingBlock(14f));
        return box;
    }

    /// Creates an elevated Spectrum 2 card with subtle outer shadow for featured panels.
    static Box elevatedCard(Widget content) {
        var box = surfaceCard(content);
        box.style(s -> s.bind(StyleKey.SHADOW, () -> Theme.from(box.environment()).metrics().elevationSm()));
        return box;
    }

    /// Creates a recessed tonal panel for previews, code strips, and grouped settings.
    static Box subtlePanel(Widget content) {
        var box = Box.create().child(content);
        box.style(s -> s
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(box.environment()).palette().surfaceSubtle()))
                .bind(StyleKey.FOREGROUND, () -> Theme.from(box.environment()).palette().textPrimary())
                .borderWidth(1f)
                .bind(StyleKey.BORDER_COLOR, () -> {
                    var theme = Theme.from(box.environment());
                    return theme.appearance() == ThemeAppearance.HIGH_CONTRAST
                            ? theme.palette().border() : theme.palette().borderSubtle();
                })
                .rounded(10f)
                .paddingInline(14f)
                .paddingBlock(12f));
        return box;
    }

    /// Builds a section heading with title, optional subtitle, and optional trailing accessory.
    static Widget sectionHeader(String title, @Nullable String subtitle, @Nullable Widget trailing) {
        var heading = text(title, 15f, 600, false).maxLines(1);
        var textCol = Flex.create(FlexDirection.BLOCK).gap(2).crossAxisAlignment(CrossAxisAlignment.STRETCH);
        if (subtitle == null || subtitle.isEmpty()) {
            textCol.children(heading);
        } else {
            textCol.children(heading, text(subtitle, 12.5f, 400, true).maxLines(2));
        }
        if (trailing == null) return textCol;
        return Flex.create(FlexDirection.INLINE).gap(12).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(FlexItem.grow(1).applyTo(textCol), trailing);
    }

    /// Creates a static TextWidget bound to the active theme's primary or secondary ink.
    static TextWidget text(String content, float fontSize, int weight, boolean secondary) {
        var widget = TextWidget.of(content);
        widget.style(s -> s.fontSize(fontSize).fontWeight(weight).bind(StyleKey.FOREGROUND, () -> {
            var p = Theme.from(widget.environment()).palette();
            return secondary ? p.textSecondary() : p.textPrimary();
        }));
        return widget;
    }

    /// Creates a reactive TextWidget bound to the active theme's primary or secondary ink.
    static TextWidget boundText(Supplier<String> content, float fontSize, int weight, boolean secondary) {
        var widget = TextWidget.bind(content);
        widget.style(s -> s.fontSize(fontSize).fontWeight(weight).bind(StyleKey.FOREGROUND, () -> {
            var p = Theme.from(widget.environment()).palette();
            return secondary ? p.textSecondary() : p.textPrimary();
        }));
        return widget;
    }

    /// Creates a secondary field label consistent across forms and inspectors.
    static TextWidget fieldLabel(String label) {
        return text(label, 12.5f, 600, true).maxLines(1);
    }

    /// Creates a reactive pill badge tinted according to the requested semantic tone.
    static Widget badge(Supplier<String> content, Tone tone) {
        var label = TextWidget.bind(content).maxLines(1);
        var pill = Box.create().child(label);
        pill.style(s -> s.rounded(999f).paddingInline(10f).paddingBlock(3f).borderWidth(1f)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(toneBg(Theme.from(pill.environment()), tone)))
                .bind(StyleKey.BORDER_COLOR, () -> toneBorder(Theme.from(pill.environment()), tone)));
        label.style(s -> s.fontSize(11f).fontWeight(600)
                .bind(StyleKey.FOREGROUND, () -> toneFg(Theme.from(label.environment()), tone)));
        return pill;
    }

    /// Creates a pill badge with static text.
    static Widget staticBadge(String content, Tone tone) {
        return badge(() -> content, tone);
    }

    /// Creates a clean Spectrum 2 metric tile with secondary label and primary-ink readout.
    static Widget kpiTile(String label, Supplier<String> value) {
        var caption = text(label, 11.5f, 500, true).maxLines(1);
        var readout = TextWidget.bind(value).maxLines(1);
        readout.style(s -> s.fontSize(16.5f).fontWeight(600)
                .bind(StyleKey.FOREGROUND, () -> Theme.from(readout.environment()).palette().textPrimary()));
        return FlexItem.grow(1).applyTo(subtlePanel(
                Flex.create(FlexDirection.BLOCK).gap(4f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                        .children(caption, readout)));
    }

    /// Creates a 1px theme-aware horizontal or vertical hairline divider.
    static Widget divider(boolean vertical) {
        var line = vertical ? Box.create().width(1f) : Box.create().height(1f);
        line.style(s -> s.bind(StyleKey.BACKGROUND, () -> {
            var theme = Theme.from(line.environment());
            return Brush.solid(theme.appearance() == ThemeAppearance.HIGH_CONTRAST
                    ? theme.palette().border() : theme.palette().borderSubtle());
        }));
        return line;
    }

    /// Styles a TextInput with crisp Spectrum 2 surface, border, and focus accent ring.
    static TextInput styledInput(TextInput input) {
        input.style(s -> s.rounded(8f).borderWidth(1f)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(input.environment()).palette().surface()))
                .bind(StyleKey.FOREGROUND, () -> Theme.from(input.environment()).palette().textPrimary())
                .bind(StyleKey.BORDER_COLOR, () -> Theme.from(input.environment()).palette().border())
                .pseudo(PseudoState.FOCUS_WITHIN, focused -> focused.bind(StyleKey.BORDER_COLOR,
                        () -> Theme.from(input.environment()).palette().accent())));
        return input;
    }

    /// Builds a labeled single-value slider row with formatted readout.
    static Widget sliderRow(String label, Signal<Float> value, float min, float max, float step,
                            Function<Float, String> format) {
        var title = text(label, 12.5f, 600, false).maxLines(1);
        var readout = boundText(() -> format.apply(value.get()), 12f, 600, true).maxLines(1);
        var header = Flex.create(FlexDirection.INLINE).gap(8f).crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(FlexItem.grow(1).applyTo(title), readout);
        var slider = new GallerySlider(value, min, max, step).semanticName(label);
        return Flex.create(FlexDirection.BLOCK).gap(3f).crossAxisAlignment(CrossAxisAlignment.STRETCH)
                .children(header, slider);
    }

    /// Resolves a calibrated badge background tint for the given semantic tone.
    static Color toneBg(Theme theme, Tone tone) {
        ThemePalette p = theme.palette();
        if (theme.appearance() == ThemeAppearance.HIGH_CONTRAST) return p.surface();
        Color base = toneColor(p, tone);
        float alpha = tone == Tone.NEUTRAL ? 0.10f : theme.appearance() == ThemeAppearance.DARK ? 0.10f : 0.12f;
        return tint(base, alpha);
    }

    /// Resolves a calibrated badge border color for the given semantic tone.
    static Color toneBorder(Theme theme, Tone tone) {
        ThemePalette p = theme.palette();
        if (theme.appearance() == ThemeAppearance.HIGH_CONTRAST) {
            return tone == Tone.NEUTRAL ? p.border() : toneColor(p, tone);
        }
        return tone == Tone.NEUTRAL ? p.borderSubtle()
                : tint(toneColor(p, tone), theme.appearance() == ThemeAppearance.DARK ? 0.28f : 0.26f);
    }

    /// Resolves a legible badge foreground color for the given semantic tone.
    static Color toneFg(Theme theme, Tone tone) {
        ThemePalette p = theme.palette();
        return tone == Tone.NEUTRAL ? p.textSecondary() : toneColor(p, tone);
    }

    /// Maps a semantic tone to its palette swatch.
    static Color toneColor(ThemePalette p, Tone tone) {
        return switch (tone) {
            case NEUTRAL -> p.textSecondary();
            case ACCENT -> p.accent();
            case INFORMATIVE -> p.informative();
            case POSITIVE -> p.positive();
            case NOTICE -> p.notice();
            case NEGATIVE -> p.negative();
        };
    }

    /// Produces a translucent copy of a color in its native color space.
    static Color tint(Color color, float alpha) {
        return Color.of(color.space(), color.c0(), color.c1(), color.c2(), Math.clamp(alpha, 0f, 1f));
    }

    /// Spectrum 2 left-rail navigation item with icon, tinted active pill, and inline-start accent bar.
    @NotNullByDefault
    static final class NavItem extends Component {
        /// Reactive selected state.
        private final ReadableSignal<Boolean> selected;
        /// Icon displayed before the label.
        private final GalleryIcons.Icon icon;
        /// Localized label text.
        private final String label;
        /// Click handler.
        private final Runnable action;
        /// Optional semantic test tag.
        private final @Nullable String tag;

        /// Creates a persistent navigation item.
        NavItem(ReadableSignal<Boolean> selected, GalleryIcons.Icon icon, String label, Runnable action) {
            this(selected, icon, label, action, null);
        }

        /// Creates a persistent navigation item with an optional test tag.
        NavItem(ReadableSignal<Boolean> selected, GalleryIcons.Icon icon, String label, Runnable action,
                @Nullable String tag) {
            this.selected = selected;
            this.icon = icon;
            this.label = label;
            this.action = action;
            this.tag = tag;
        }

        /// Builds a Button backed by a reactive Spectrum 2 navigation skin.
        @Override
        protected Widget build(BuildContext cx) {
            var button = Button.of(label, action);
            button.semanticName(label);
            if (tag != null) button.testTag(tag);
            button.skin(new Skin(this));
            button.style(s -> s
                    .cursor(CursorShape.POINTER)
                    .bind(StyleKey.BACKGROUND, () -> {
                        boolean active = Boolean.TRUE.equals(selected.get());
                        var p = Theme.from(button.environment()).palette();
                        return Brush.solid(active ? p.selectionFill() : Color.TRANSPARENT);
                    })
                    .bind(StyleKey.FOREGROUND, () -> {
                        boolean active = Boolean.TRUE.equals(selected.get());
                        var p = Theme.from(button.environment()).palette();
                        return active ? p.textPrimary() : p.textSecondary();
                    }));
            return button;
        }

        /// Spectrum 2 sidebar item skin preserving focus across selection changes.
        @NotNullByDefault
        private static final class Skin implements ControlSkin<Button> {
            /// Owning configuration.
            private final NavItem owner;
            /// Cached label shaping snapshot from the latest measure pass.
            private @Nullable TextLayoutResult layout;
            /// Weight used when shaping the cached label.
            private float cachedWeight = -1f;
            /// Fallback font chain used when shaping the cached label.
            private @Nullable FontFallbackChain cachedFonts;

            /// Binds the skin to its navigation item descriptor.
            Skin(NavItem owner) {
                this.owner = owner;
            }

            /// Shapes the label using the environment font chain and requested weight.
            private TextLayoutResult shape(Button c, float weight) {
                var env = c.environment();
                var chain = env.get(TextWidget.FONTS);
                cachedFonts = chain;
                var style = TextStyle.builder(chain, Theme.from(env).fontSize(ControlSize.M))
                        .variations(java.util.List.of(VariationSetting.weight(weight))).build();
                var limits = new TextLayoutConstraints(Float.POSITIVE_INFINITY,
                        env.get(Environment.WRITING_MODE), env.get(Environment.TEXT_DIRECTION),
                        TextAlign.START, 0, 64);
                return new TextLayoutEngine().layout(TextParagraph.of(owner.label, style), limits);
            }

            /// Reports density-aware intrinsic extent.
            @Override
            public float intrinsic(Button c, IntrinsicKind kind, float crossExtent) {
                var theme = Theme.from(c.environment());
                boolean vertical = c.environment().get(Environment.WRITING_MODE).isVertical();
                boolean inlineKind = kind == IntrinsicKind.MIN_INLINE || kind == IntrinsicKind.MAX_INLINE;
                boolean active = Boolean.TRUE.equals(owner.selected.peek());
                var measured = shape(c, active ? 600f : 400f);
                float textSpan = vertical ? measured.extent().height() : measured.extent().width();
                float block = Math.max(32f, theme.height(ControlSize.M) + 2f);
                float inline = 12f + 16f + 10f + textSpan + 12f;
                return inlineKind ? inline : block;
            }

            /// Measures the item filling the available rail width or vertical height.
            @Override
            public LayoutMetrics measure(Button c, LayoutContext cx, BoxConstraints limits) {
                var theme = Theme.from(c.environment());
                boolean vertical = c.environment().get(Environment.WRITING_MODE).isVertical();
                boolean active = Boolean.TRUE.equals(owner.selected.peek());
                float weight = active ? 600f : 400f;
                layout = shape(c, weight);
                cachedWeight = weight;
                float textSpan = vertical ? layout.extent().height() : layout.extent().width();
                float block = Math.max(32f, theme.height(ControlSize.M) + 2f);
                float minInline = 12f + 16f + 10f + textSpan + 12f;
                float inline = vertical
                        ? (Float.isFinite(limits.maxHeight()) ? Math.max(minInline, limits.maxHeight()) : minInline)
                        : (Float.isFinite(limits.maxWidth()) ? Math.max(minInline, limits.maxWidth()) : minInline);
                var size = limits.constrain(vertical ? new Size(block, inline) : new Size(inline, block));
                return LayoutMetrics.of(size.width(), size.height());
            }

            /// Draws the rounded background pill, inline-start accent bar, icon, label, and focus ring.
            @Override
            public void paint(Button c, Canvas canvas, Rect box, float scale) {
                if (box.isEmpty()) return;
                var env = c.environment();
                var theme = Theme.from(env);
                var p = theme.palette();
                boolean active = Boolean.TRUE.equals(owner.selected.peek());
                boolean disabled = c.isDisabled();
                int mask = c.pseudoStateMask();
                boolean hover = !disabled && (mask & PseudoState.HOVERED.mask()) != 0;
                boolean pressed = !disabled && (mask & PseudoState.PRESSED.mask()) != 0;
                boolean vertical = env.get(Environment.WRITING_MODE).isVertical();
                boolean rtl = !vertical && env.get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
                float radius = 8f;
                var pill = RoundedRect.of(box.x(), box.y(), box.width(), box.height(), radius);
                if (active) {
                    canvas.fillRoundedRect(pill, Brush.solid(p.selectionFill()));
                    if (theme.appearance() == ThemeAppearance.HIGH_CONTRAST) {
                        canvas.strokeRoundedRect(pill, 1f, Brush.solid(p.accent()));
                    }
                    var bar = vertical
                            ? RoundedRect.of(box.x() + 7f, box.y() + 1f, Math.max(4f, box.width() - 14f), 3f, 1.5f)
                            : RoundedRect.of(rtl ? box.maxX() - 3f : box.x(), box.y() + 6f, 3f,
                                    Math.max(4f, box.height() - 12f), 1.5f);
                    canvas.fillRoundedRect(bar, Brush.solid(p.accent()));
                } else if (pressed) {
                    canvas.fillRoundedRect(pill, Brush.solid(p.surfaceActive()));
                } else if (hover) {
                    canvas.fillRoundedRect(pill, Brush.solid(p.surfaceHover()));
                }
                float desiredWeight = active ? 600f : 400f;
                var currentFonts = env.get(TextWidget.FONTS);
                if (layout == null || cachedWeight != desiredWeight || cachedFonts != currentFonts) {
                    layout = shape(c, desiredWeight);
                    cachedWeight = desiredWeight;
                }
                var shaped = layout;
                var iconColor = disabled ? p.textDisabled() : active ? p.accent() : p.textSecondary();
                var textColor = disabled ? p.textDisabled() : active ? p.textPrimary() : p.textPrimary();
                canvas.withClip(pill, clip -> {
                    if (vertical) {
                        var iconRect = new Rect(box.centerX() - 8f, box.y() + 10f, 16f, 16f);
                        GalleryIcons.paint(clip, owner.icon, iconRect, iconColor, 1.5f);
                        float tx = box.centerX() - shaped.extent().width() / 2f;
                        float ty = box.y() + 34f;
                        clip.drawGlyphRuns(shaped.glyphRuns(), tx, ty, Brush.solid(textColor));
                    } else {
                        float iconX = rtl ? box.maxX() - 28f : box.x() + 12f;
                        var iconRect = new Rect(iconX, box.centerY() - 8f, 16f, 16f);
                        GalleryIcons.paint(clip, owner.icon, iconRect, iconColor, 1.5f);
                        float tx = rtl ? iconX - 10f - shaped.extent().width() : iconX + 26f;
                        float ty = box.centerY() - shaped.extent().height() / 2f;
                        clip.drawGlyphRuns(shaped.glyphRuns(), tx, ty, Brush.solid(textColor));
                    }
                });
                if ((mask & PseudoState.FOCUS_VISIBLE.mask()) != 0 && !disabled) {
                    var inset = box.inset(1f, 1f);
                    canvas.strokeRoundedRect(RoundedRect.of(inset, CornerRadii.all(radius - 1f)),
                            2f, Brush.solid(p.focusRing()));
                }
            }
        }
    }

    /// Compact selectable Spectrum 2 filter or toggle chip preserving keyboard focus on toggle.
    @NotNullByDefault
    static final class FilterChip extends Component {
        /// Reactive selected state.
        private final ReadableSignal<Boolean> selected;
        /// Display caption.
        private final String label;
        /// Activation handler.
        private final Runnable action;
        /// Optional leading icon.
        private final @Nullable GalleryIcons.Icon icon;

        /// Creates a text-only filter chip.
        FilterChip(ReadableSignal<Boolean> selected, String label, Runnable action) {
            this(selected, label, action, null);
        }

        /// Creates a filter chip with an optional leading icon.
        FilterChip(ReadableSignal<Boolean> selected, String label, Runnable action, @Nullable GalleryIcons.Icon icon) {
            this.selected = selected;
            this.label = label;
            this.action = action;
            this.icon = icon;
        }

        /// Builds a Button rendered as a Spectrum 2 pill chip.
        @Override
        protected Widget build(BuildContext cx) {
            var button = Button.of(label, action);
            button.semanticName(label);
            button.skin(new Skin(this));
            button.style(s -> s
                    .cursor(CursorShape.POINTER)
                    .bind(StyleKey.BACKGROUND, () -> {
                        boolean active = Boolean.TRUE.equals(selected.get());
                        var p = Theme.from(button.environment()).palette();
                        return Brush.solid(active ? p.accent() : p.surface());
                    })
                    .bind(StyleKey.FOREGROUND, () -> {
                        boolean active = Boolean.TRUE.equals(selected.get());
                        var p = Theme.from(button.environment()).palette();
                        return active ? p.onAccent() : p.textPrimary();
                    }));
            return button;
        }

        /// Chip skin using solid accent when active and bordered surface when inactive.
        @NotNullByDefault
        private static final class Skin implements ControlSkin<Button> {
            /// Owning chip definition.
            private final FilterChip owner;
            /// Latest shaped label.
            private @Nullable TextLayoutResult layout;
            /// Fallback font chain used when shaping the cached label.
            private @Nullable FontFallbackChain cachedFonts;

            /// Binds the skin to its chip descriptor.
            Skin(FilterChip owner) {
                this.owner = owner;
            }

            /// Shapes the label at compact size.
            private TextLayoutResult shape(Button c) {
                var env = c.environment();
                var chain = env.get(TextWidget.FONTS);
                cachedFonts = chain;
                var style = TextStyle.builder(chain, Theme.from(env).fontSize(ControlSize.S))
                        .variations(java.util.List.of(VariationSetting.weight(500f))).build();
                var limits = new TextLayoutConstraints(Float.POSITIVE_INFINITY,
                        env.get(Environment.WRITING_MODE), env.get(Environment.TEXT_DIRECTION),
                        TextAlign.START, 0, 64);
                return new TextLayoutEngine().layout(TextParagraph.of(owner.label, style), limits);
            }

            /// Reports intrinsic inline or block extent.
            @Override
            public float intrinsic(Button c, IntrinsicKind kind, float crossExtent) {
                var theme = Theme.from(c.environment());
                boolean vertical = c.environment().get(Environment.WRITING_MODE).isVertical();
                boolean inlineKind = kind == IntrinsicKind.MIN_INLINE || kind == IntrinsicKind.MAX_INLINE;
                var measured = shape(c);
                float textSpan = vertical ? measured.extent().height() : measured.extent().width();
                float iconExtra = owner.icon == null ? 0f : 18f;
                float block = Math.max(26f, theme.height(ControlSize.S));
                float inline = Math.max(block, textSpan + iconExtra + 20f);
                return inlineKind ? inline : block;
            }

            /// Measures compact pill bounds.
            @Override
            public LayoutMetrics measure(Button c, LayoutContext cx, BoxConstraints limits) {
                var theme = Theme.from(c.environment());
                boolean vertical = c.environment().get(Environment.WRITING_MODE).isVertical();
                layout = shape(c);
                float textSpan = vertical ? layout.extent().height() : layout.extent().width();
                float iconExtra = owner.icon == null ? 0f : 18f;
                float block = Math.max(26f, theme.height(ControlSize.S));
                float inline = Math.max(block, textSpan + iconExtra + 20f);
                var constrained = limits.constrain(vertical ? new Size(block, inline) : new Size(inline, block));
                return LayoutMetrics.of(constrained.width(), constrained.height());
            }

            /// Paints fill, border, optional icon, label, and focus ring.
            @Override
            public void paint(Button c, Canvas canvas, Rect box, float scale) {
                if (box.isEmpty()) return;
                var env = c.environment();
                var p = Theme.from(env).palette();
                boolean active = Boolean.TRUE.equals(owner.selected.peek());
                int mask = c.pseudoStateMask();
                boolean hover = !c.isDisabled() && (mask & PseudoState.HOVERED.mask()) != 0;
                boolean pressed = !c.isDisabled() && (mask & PseudoState.PRESSED.mask()) != 0;
                float radius = Math.min(box.width(), box.height()) / 2f;
                var pill = RoundedRect.of(box.x(), box.y(), box.width(), box.height(), radius);
                Color bg = active
                        ? (pressed ? p.accentActive() : hover ? p.accentHover() : p.accent())
                        : (pressed ? p.surfaceActive() : hover ? p.surfaceHover() : p.surface());
                Color fg = active ? p.onAccent() : p.textPrimary();
                canvas.fillRoundedRect(pill, Brush.solid(bg));
                if (!active) {
                    var inset = box.inset(0.5f, 0.5f);
                    canvas.strokeRoundedRect(RoundedRect.of(inset, CornerRadii.all(Math.max(0f, radius - 0.5f))),
                            1f, Brush.solid(hover ? p.borderStrong() : p.border()));
                }
                if (layout == null || cachedFonts != env.get(TextWidget.FONTS)) layout = shape(c);
                var shaped = layout;
                boolean vertical = env.get(Environment.WRITING_MODE).isVertical();
                boolean rtl = !vertical && env.get(Environment.TEXT_DIRECTION) == TextDirection.RTL;
                canvas.withClip(pill, clip -> {
                    if (owner.icon != null) {
                        if (vertical) {
                            float total = 14f + 5f + shaped.extent().height();
                            float start = box.centerY() - total / 2f;
                            GalleryIcons.paint(clip, owner.icon, new Rect(box.centerX() - 7f, start, 14f, 14f), fg, 1.4f);
                            clip.drawGlyphRuns(shaped.glyphRuns(),
                                    box.centerX() - shaped.extent().width() / 2f, start + 19f, Brush.solid(fg));
                        } else {
                            float total = 14f + 5f + shaped.extent().width();
                            float start = box.centerX() - total / 2f;
                            float iconX = rtl ? start + shaped.extent().width() + 5f : start;
                            float textX = rtl ? start : start + 19f;
                            GalleryIcons.paint(clip, owner.icon, new Rect(iconX, box.centerY() - 7f, 14f, 14f), fg, 1.4f);
                            clip.drawGlyphRuns(shaped.glyphRuns(),
                                    textX, box.centerY() - shaped.extent().height() / 2f, Brush.solid(fg));
                        }
                    } else {
                        clip.drawGlyphRuns(shaped.glyphRuns(),
                                box.centerX() - shaped.extent().width() / 2f,
                                box.centerY() - shaped.extent().height() / 2f, Brush.solid(fg));
                    }
                });
                if ((mask & PseudoState.FOCUS_VISIBLE.mask()) != 0 && !c.isDisabled()) {
                    var inset = box.inset(1f, 1f);
                    canvas.strokeRoundedRect(RoundedRect.of(inset, CornerRadii.all(Math.max(0f, radius - 1f))),
                            2f, Brush.solid(p.focusRing()));
                }
            }
        }
    }

    /// Accessible single-value Spectrum 2 slider bound directly to a float signal.
    @NotNullByDefault
    static final class GallerySlider extends Widget implements OverlayPainter {
        /// Default grab cursor feedback.
        private static final StyleSheet DEFAULT_STYLE = new StyleBuilder().cursor(CursorShape.GRAB).build();
        /// Reactive value backing the slider.
        private final Signal<Float> value;
        /// Inclusive minimum domain bound.
        private final float min;
        /// Inclusive maximum domain bound.
        private final float max;
        /// Snap/keyboard step increment.
        private final float step;
        /// Captured pointer identifier, or -1 when idle.
        private int dragPointer = -1;

        /// Creates a slider over the finite interval [min, max].
        GallerySlider(Signal<Float> value, float min, float max, float step) {
            this.value = Objects.requireNonNull(value);
            this.min = min;
            this.max = max;
            this.step = step;
            focusable(true);
            onPointer(EventPhase.AT_TARGET, this::handlePointer);
            onKey(EventPhase.AT_TARGET, this::handleKey);
        }

        /// Supplies grab cursor feedback without overriding inline styles.
        @Override
        protected StyleSheet defaultStyle() {
            return DEFAULT_STYLE;
        }

        /// Publishes slider semantics for assistive clients.
        @Override
        public SemanticRole semanticRole() {
            return SemanticRole.SLIDER;
        }

        /// Publishes the minimum domain value.
        @Override
        public @Nullable Double semanticValueMin() {
            return (double) min;
        }

        /// Publishes the maximum domain value.
        @Override
        public @Nullable Double semanticValueMax() {
            return (double) max;
        }

        /// Publishes the current clamped value.
        @Override
        public @Nullable Double semanticValueNow() {
            return (double) clamped();
        }

        /// Tracks value and theme changes for repaint.
        @Override
        protected void onMount() {
            super.onMount();
            watchPaint(() -> {
                value.get();
                Theme.from(environment());
            });
        }

        /// Drops active drag pointer state on unmount.
        @Override
        protected void onUnmount() {
            dragPointer = -1;
            super.onUnmount();
        }

        /// Returns the current value clamped to [min, max].
        private float clamped() {
            return Math.clamp(value.peek(), min, max);
        }

        /// Writes a clamped value and invalidates semantics on change.
        private void setValue(float next) {
            float bounded = Math.clamp(next, min, max);
            if (Float.compare(value.peek(), bounded) != 0) {
                value.set(bounded);
                if (isMounted()) markDirty(DirtyDomain.SEMANTICS);
            }
        }

        /// Quantizes a normalized fraction into the slider domain.
        private void applyFraction(float fraction) {
            float raw = min + Math.clamp(fraction, 0f, 1f) * (max - min);
            float snapped = step > 0f ? min + Math.round((raw - min) / step) * step : raw;
            setValue(snapped);
        }

        /// Handles click, drag capture, and release.
        private void handlePointer(RoutedEventContext<PointerEvent> cx) {
            var ev = cx.event();
            var dispatcher = runtime().inputDispatcher();
            if (ev.action() == PointerAction.CANCEL && ev.pointerId() == dragPointer) {
                dispatcher.releasePointerCapture(dragPointer);
                dragPointer = -1;
                setPseudoState(PseudoState.PRESSED, false);
                cx.preventDefault();
                cx.stopPropagation();
                return;
            }
            var hits = runtime().lastHitTestSnapshot();
            var entry = hits == null ? null : hits.entry(this, null);
            if (entry == null) return;
            var bounds = entry.worldBounds();
            boolean vertical = environment().get(Environment.WRITING_MODE).isVertical();
            float fraction = vertical
                    ? (bounds.maxY() - ev.y() - 9f) / Math.max(1f, bounds.height() - 18f)
                    : (ev.x() - bounds.x() - 9f) / Math.max(1f, bounds.width() - 18f);
            if (ev.action() == PointerAction.DOWN && ev.button() <= 1 && dragPointer < 0) {
                if (isDisabled() || hits.isBlocked(this, null)) return;
                dragPointer = ev.pointerId();
                runtime().focusManager().requestFocus(new FocusTarget(this, null), false);
                dispatcher.setPointerCapture(dragPointer, this, null);
                setPseudoState(PseudoState.PRESSED, true);
                applyFraction(fraction);
                cx.preventDefault();
                cx.stopPropagation();
            } else if (ev.pointerId() == dragPointer) {
                if (ev.action() == PointerAction.MOVE) {
                    applyFraction(fraction);
                } else if (ev.action() == PointerAction.UP) {
                    dispatcher.releasePointerCapture(dragPointer);
                    dragPointer = -1;
                    setPseudoState(PseudoState.PRESSED, false);
                }
                cx.preventDefault();
                cx.stopPropagation();
            }
        }

        /// Handles arrow and boundary keys.
        private void handleKey(RoutedEventContext<KeyEvent> cx) {
            if (isDisabled()) return;
            if (cx.event().action() != KeyAction.DOWN && cx.event().action() != KeyAction.REPEAT) return;
            float current = clamped();
            float delta = step > 0f ? step : (max - min) * 0.05f;
            float next = switch (cx.event().physicalKey()) {
                case LEFT, DOWN -> current - delta;
                case RIGHT, UP -> current + delta;
                case HOME -> min;
                case END -> max;
                default -> Float.NaN;
            };
            if (!Float.isNaN(next)) {
                setValue(next);
                cx.preventDefault();
                cx.stopPropagation();
            }
        }

        /// Reserves full inline span with a 24dp hit target.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
            boolean vertical = cx.writingMode().isVertical();
            float span = vertical ? limits.maxHeight() : limits.maxWidth();
            if (!Float.isFinite(span)) span = 200f;
            var size = limits.constrain(vertical ? new Size(24f, span) : new Size(span, 24f));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Draws the track and thumb along the active writing axis.
        @Override
        public void paintOverlay(Canvas canvas, Rect area) {
            if (environment().get(Environment.WRITING_MODE).isVertical()) {
                canvas.withTransform(new Affine(0f, 1f, 0f, -1f, 0f, area.height()),
                        c -> paintTrack(c, area.height(), area.width()));
            } else {
                paintTrack(canvas, area.width(), area.height());
            }
        }

        /// Renders the Spectrum 2 track, accent fill, circular thumb, and focus halo.
        private void paintTrack(Canvas canvas, float length, float thickness) {
            if (length < 20f || thickness <= 0f) return;
            var theme = Theme.from(environment());
            var p = theme.palette();
            float pad = 9f;
            float trackW = Math.max(1f, length - pad * 2f);
            float cy = thickness / 2f;
            float trackH = 4f;
            float frac = Math.clamp((clamped() - min) / Math.max(1e-6f, max - min), 0f, 1f);
            float thumbX = pad + frac * trackW;
            canvas.fillRoundedRect(RoundedRect.of(pad, cy - trackH / 2f, trackW, trackH, trackH / 2f),
                    Brush.solid(p.surfaceActive()));
            canvas.fillRoundedRect(RoundedRect.of(pad, cy - trackH / 2f, Math.max(0f, thumbX - pad), trackH, trackH / 2f),
                    Brush.solid(isDisabled() ? p.textDisabled() : p.accent()));
            float r = (pseudoStateMask() & PseudoState.PRESSED.mask()) != 0 ? 8f : 7f;
            var thumb = RoundedRect.of(thumbX - r, cy - r, r * 2f, r * 2f, r);
            canvas.drawShadow(thumb, theme.metrics().elevationSm());
            canvas.fillRoundedRect(thumb, Brush.solid(p.surface()));
            canvas.strokeRoundedRect(thumb, 2f, Brush.solid(isDisabled() ? p.textDisabled() : p.accent()));
            if ((pseudoStateMask() & PseudoState.FOCUS_VISIBLE.mask()) != 0) {
                var ring = RoundedRect.of(thumbX - r - 3f, cy - r - 3f, (r + 3f) * 2f, (r + 3f) * 2f, r + 3f);
                canvas.strokeRoundedRect(ring, 2f, Brush.solid(p.focusRing()));
            }
        }
    }

    /// Compact titlebar action with a stable keyboard focus target.
    @NotNullByDefault
    static final class HeaderIconButton extends Component {
        /// Both axes track the small menu trigger height.
        private static final StyleKey<Float> SIDE = new StyleKey<>(28f, DirtyDomain.LAYOUT, null);
        private final Supplier<GalleryIcons.Icon> icon;
        private final ReadableSignal<Boolean> active;
        private final Supplier<String> accessibleName;
        private final Runnable action;

        HeaderIconButton(GalleryIcons.Icon icon, ReadableSignal<Boolean> active,
                         Supplier<String> accessibleName, Runnable action) {
            this(() -> icon, active, accessibleName, action);
        }

        HeaderIconButton(Supplier<GalleryIcons.Icon> icon, ReadableSignal<Boolean> active,
                         Supplier<String> accessibleName, Runnable action) {
            this.icon = icon;
            this.active = active;
            this.accessibleName = accessibleName;
            this.action = action;
        }

        @Override protected Widget build(BuildContext cx) {
            var button = Button.of("", action);
            button.semanticName(accessibleName.get());
            button.skin(new Skin(this));
            button.style(s -> s.cursor(CursorShape.POINTER)
                    .bind(SIDE, () -> Theme.from(button.environment()).height(ControlSize.S))
                    .bind(StyleKey.FOREGROUND, () -> {
                        icon.get();
                        var palette = Theme.from(button.environment()).palette();
                        return active.get() ? palette.accent() : palette.textSecondary();
                    }));
            return button;
        }

        /// Quiet utility glyph with separate toggle and keyboard focus feedback.
        @NotNullByDefault
        private record Skin(HeaderIconButton owner) implements ControlSkin<Button> {
            @Override public float intrinsic(Button c, IntrinsicKind kind, float crossExtent) {
                return c.target(SIDE);
            }

            @Override public LayoutMetrics measure(Button c, LayoutContext cx, BoxConstraints limits) {
                float side = c.target(SIDE);
                var size = limits.constrain(new Size(side, side));
                return LayoutMetrics.of(size.width(), size.height());
            }

            @Override public void paint(Button c, Canvas canvas, Rect box, float scale) {
                var theme = Theme.from(c.environment());
                var p = theme.palette();
                boolean contrast = theme.appearance() == ThemeAppearance.HIGH_CONTRAST;
                int mask = c.pseudoStateMask();
                boolean disabled = c.isDisabled() || (mask & PseudoState.DISABLED.mask()) != 0;
                boolean on = !disabled && owner.active.peek();
                boolean pressed = !disabled && (mask & PseudoState.PRESSED.mask()) != 0;
                boolean hover = !disabled && (mask & PseudoState.HOVERED.mask()) != 0;
                if (on || pressed || hover) {
                    var chip = RoundedRect.of(box, CornerRadii.all(5));
                    canvas.fillRoundedRect(chip, Brush.solid(on ? p.selectionFill()
                            : pressed ? p.surfaceActive() : p.surfaceHover()));
                    if (contrast) canvas.strokeRoundedRect(chip, 1, Brush.solid(on ? p.accent() : p.borderStrong()));
                }
                var ink = disabled ? p.textDisabled() : on ? p.accent()
                        : hover || pressed ? p.textPrimary() : p.textSecondary();
                float size = box.width() < 26f ? 14f : 16f;
                var bounds = new Rect(box.centerX() - size / 2, box.centerY() - size / 2, size, size);
                GalleryIcons.paint(canvas, owner.icon.get(), bounds, ink, 1.45f);
                if (!disabled && (mask & PseudoState.FOCUS_VISIBLE.mask()) != 0) {
                    canvas.strokeRoundedRect(RoundedRect.of(box.inset(1, 1), CornerRadii.all(4)),
                            2, Brush.solid(p.focusRing()));
                }
            }
        }
    }
}
