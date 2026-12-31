package org.glavo.oruto.example.gallery;

import java.util.List;
import java.util.function.Supplier;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.CornerRadii;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.View;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.component.WidgetSource;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.input.PointerEvent;
import org.glavo.oruto.core.input.RoutedEventContext;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.scene.UnderlayPainter;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.Text;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.font.VariationSetting;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.text.FontFallbackChain;
import org.glavo.oruto.text.TextAlign;
import org.glavo.oruto.text.TextDirection;
import org.glavo.oruto.text.TextLayoutConstraints;
import org.glavo.oruto.text.TextLayoutEngine;
import org.glavo.oruto.text.TextLayoutResult;
import org.glavo.oruto.text.TextParagraph;
import org.glavo.oruto.text.TextStyle;
import org.glavo.oruto.theme.AdaptivePolicy;
import org.glavo.oruto.theme.ControlSize;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.ThemeAppearance;
import org.glavo.oruto.theme.ThemePalette;
import org.glavo.oruto.theme.material3.M3Ripple;
import org.glavo.oruto.theme.material3.M3StateLayer;
import org.glavo.oruto.theme.material3.Material3Elevation;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.widgets.Badge;
import org.glavo.oruto.widgets.Divider;
import org.glavo.oruto.widgets.Tag;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Shared declarative design primitives built on top of standard Oruto widgets across every gallery room.
@NotNullByDefault
final class GalleryComponents {
    /// Semantic color intent for pills, badges, and KPI readouts.
    enum Tone {
        /// Neutral muted gray.
        NEUTRAL,
        /// Primary theme accent color.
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

    /// Maps a gallery tone to the standard widget tone enumeration.
    static org.glavo.oruto.widgets.Tone widgetTone(Tone tone) {
        return switch (tone) {
            case NEUTRAL -> org.glavo.oruto.widgets.Tone.NEUTRAL;
            case ACCENT -> org.glavo.oruto.widgets.Tone.ACCENT;
            case INFORMATIVE -> org.glavo.oruto.widgets.Tone.INFORMATIVE;
            case POSITIVE -> org.glavo.oruto.widgets.Tone.POSITIVE;
            case NOTICE -> org.glavo.oruto.widgets.Tone.WARNING;
            case NEGATIVE -> org.glavo.oruto.widgets.Tone.NEGATIVE;
        };
    }

    /// Builds a page header with display title, optional subtitle, and optional trailing control.
    static WidgetSpec pageHeader(ReadableSignal<Theme> theme, String title, @Nullable String subtitle,
                                 @Nullable WidgetSpec trailing) {
        var heading = text(theme, title, 22f, 700, false).maxLines(1);
        var textCol = Flex.block().gap(3f).crossAxisAlignment(CrossAxisAlignment.START);
        if (subtitle == null || subtitle.isEmpty()) {
            textCol = textCol.children(heading);
        } else {
            textCol = textCol.children(heading, text(theme, subtitle, 13f, 400, true).maxLines(2));
        }
        return trailing == null ? textCol
                : Flex.inline(Flex.grow(1f, textCol), trailing).gap(16f).crossAxisAlignment(CrossAxisAlignment.CENTER);
    }

    /// Returns the opt-in Material extension without synthesizing fallback tokens.
    static @Nullable Material3Tokens m3Tokens(Environment env) {
        return Theme.from(env).extension(Material3Tokens.class);
    }

    /// Reports whether the active theme in {@code env} belongs to the Fluent 2 family.
    static boolean isFluent2(Environment env) {
        return isFluent2(Theme.from(env));
    }

    /// Reports whether {@code theme} belongs to the Fluent 2 family.
    static boolean isFluent2(Theme theme) {
        return theme.extension(AdaptivePolicy.class) == AdaptivePolicy.FLUENT_2;
    }

    /// Leaf spec hosting a theme-aware elevated surface card with optional M3 elevation underlay.
    @NotNullByDefault
    private record CardSurfaceSpec(WidgetSpec content) implements WidgetSpec {
        /// Materializes the elevated card surface with its focus-within outline and M3 underlay.
        @Override
        public Widget materialize() {
            var box = BoxWidget.create().child(content.materialize());
            box.style(s -> s
                    .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(box.environment()).palette().surface()))
                    .bind(StyleKey.FOREGROUND, () -> Theme.from(box.environment()).palette().textPrimary())
                    .borderWidth(1f)
                    .bind(StyleKey.BORDER_COLOR, () -> {
                        if (panelBorder(box) == 0f) return Color.TRANSPARENT;
                        var theme = Theme.from(box.environment());
                        return theme.appearance() == ThemeAppearance.HIGH_CONTRAST
                                ? theme.palette().border() : theme.palette().borderSubtle();
                    })
                    .pseudo(PseudoState.FOCUS_WITHIN, focused -> focused.bind(StyleKey.BORDER_COLOR,
                            () -> Theme.from(box.environment()).palette().accent()))
                    .bind(StyleKey.CORNER_RADII, () -> CornerRadii.all(
                            m3Tokens(box.environment()) != null ? 16f : isFluent2(box.environment()) ? 8f : 12f))
                    .bind(StyleKey.PADDING_INLINE, () -> m3Tokens(box.environment()) != null ? 20f : 18f)
                    .bind(StyleKey.PADDING_BLOCK, () -> m3Tokens(box.environment()) != null ? 18f : 14f));
            return new CardSurface(box);
        }
    }

    /// Draws the optional shadow outside the padded card.
    @NotNullByDefault
    private static final class CardSurface extends Component implements UnderlayPainter {
        /// Styled content shared by all theme packs.
        private final BoxWidget box;

        /// Retains a single padded child.
        CardSurface(BoxWidget box) { this.box = box; }

        /// Delegates layout to the original card.
        @Override protected Widget build(BuildContext cx) { return box; }

        /// Adds elevation only when Material tokens are installed.
        @Override public void paintUnderlay(Canvas canvas, Rect bounds) {
            @Nullable var tokens = m3Tokens(environment());
            if (tokens != null) Material3Elevation.drawElevation(canvas,
                    RoundedRect.of(bounds, CornerRadii.all(tokens.shapes().large())), tokens.colors(), 1, 1f);
        }
    }

    /// Uses tonal separation except in high contrast and on keyboard focus.
    private static float panelBorder(BoxWidget box) {
        return m3Tokens(box.environment()) == null
                || Theme.from(box.environment()).appearance() == ThemeAppearance.HIGH_CONTRAST ? 1f : 0f;
    }

    /// Reserves the focus outline so pressing a child cannot reflow the card under the pointer.
    static WidgetSpec surfaceCard(WidgetSpec content) {
        return new CardSurfaceSpec(content);
    }

    /// Creates a recessed tonal panel for previews, code strips, and grouped settings.
    static Box subtlePanel(ReadableSignal<Theme> theme, WidgetSpec content) {
        return Box.of(content).styleConfigurer(s -> s
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(theme.get().palette().surfaceSubtle()))
                .bind(StyleKey.FOREGROUND, () -> theme.get().palette().textPrimary())
                .bind(StyleKey.BORDER_WIDTH, () -> {
                    var current = theme.get();
                    return current.extension(Material3Tokens.class) == null
                            || current.appearance() == ThemeAppearance.HIGH_CONTRAST ? 1f : 0f;
                })
                .bind(StyleKey.BORDER_COLOR, () -> {
                    var current = theme.get();
                    return current.appearance() == ThemeAppearance.HIGH_CONTRAST
                            ? current.palette().border() : current.palette().borderSubtle();
                })
                .bind(StyleKey.CORNER_RADII, () -> CornerRadii.all(
                        theme.get().extension(Material3Tokens.class) != null ? 12f
                                : isFluent2(theme.get()) ? 6f : 10f))
                .paddingInline(14f)
                .paddingBlock(12f));
    }

    /// Builds a section heading with title, optional subtitle, and optional trailing accessory.
    static WidgetSpec sectionHeader(ReadableSignal<Theme> theme, String title, @Nullable String subtitle,
                                    @Nullable WidgetSpec trailing) {
        var heading = text(theme, title, 15f, 600, false).maxLines(1);
        var textCol = Flex.block().gap(2f).crossAxisAlignment(CrossAxisAlignment.STRETCH);
        if (subtitle == null || subtitle.isEmpty()) {
            textCol = textCol.children(heading);
        } else {
            textCol = textCol.children(heading, text(theme, subtitle, 12.5f, 400, true).maxLines(2));
        }
        if (trailing == null) return textCol;
        return Flex.inline(Flex.grow(1f, textCol), trailing).gap(12f).crossAxisAlignment(CrossAxisAlignment.CENTER);
    }

    /// Creates a static declarative {@link Text} bound to the active theme's primary or secondary ink.
    static Text text(ReadableSignal<Theme> theme, String content, float fontSize, int weight, boolean secondary) {
        return Text.of(content).fontSize(fontSize).fontWeight(weight).color(Signal.computed(() -> {
            var p = theme.get().palette();
            return secondary ? p.textSecondary() : p.textPrimary();
        }));
    }

    /// Creates a reactive declarative {@link Text} bound to the active theme's primary or secondary ink.
    static Text boundText(ReadableSignal<Theme> theme, Supplier<String> content, float fontSize, int weight,
                          boolean secondary) {
        return boundText(theme, Signal.computed(content), fontSize, weight, secondary);
    }

    /// Creates a reactive declarative {@link Text} bound to a signal and active theme ink.
    static Text boundText(ReadableSignal<Theme> theme, ReadableSignal<String> content, float fontSize, int weight,
                          boolean secondary) {
        return Text.of(content).fontSize(fontSize).fontWeight(weight).color(Signal.computed(() -> {
            var p = theme.get().palette();
            return secondary ? p.textSecondary() : p.textPrimary();
        }));
    }

    /// Creates a secondary field label consistent across forms and inspectors.
    static Text fieldLabel(ReadableSignal<Theme> theme, String label) {
        return text(theme, label, 12.5f, 600, true).maxLines(1);
    }

    /// Aligns each control with the start of its label and fills the available column.
    static WidgetSpec studioField(ReadableSignal<Theme> theme, String label, WidgetSpec control) {
        return Flex.block(fieldLabel(theme, label), control).gap(6f).crossAxisAlignment(CrossAxisAlignment.STRETCH);
    }

    /// Creates a reactive pill badge delegating to standard {@link Badge}.
    static Badge badge(Supplier<String> content, Tone tone) {
        return Badge.of(Signal.computed(content), widgetTone(tone));
    }

    /// Creates a static pill badge delegating to standard {@link Badge}.
    static Badge staticBadge(String content, Tone tone) {
        return Badge.of(content, widgetTone(tone));
    }

    /// Creates a clean metric tile with secondary label and primary-ink readout.
    static WidgetSpec kpiTile(ReadableSignal<Theme> theme, String label, Supplier<String> value) {
        var caption = text(theme, label, 11.5f, 500, true).maxLines(1);
        var readout = boundText(theme, value, 16.5f, 600, false).maxLines(1);
        return subtlePanel(theme, Flex.block(caption, readout).gap(4f).crossAxisAlignment(CrossAxisAlignment.STRETCH));
    }

    /// Creates an explicit vertical or horizontal hairline divider using standard {@link Divider}.
    static Divider divider(boolean verticalLine) {
        return verticalLine ? Divider.vertical() : Divider.horizontal();
    }

    /// Creates a selectable pill tag backed by standard {@link Tag}.
    static Tag selectableTag(ReadableSignal<Boolean> selected, String label, Runnable action) {
        return Tag.of(label).selectable(selected, ignored -> action.run()).size(ControlSize.S);
    }

    /// Styles a TextInput with theme-aware surface, border, and focus accent ring.
    static TextInput styledInput(TextInput input) {
        input.style(s -> s.rounded(8f).borderWidth(1f)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(Theme.from(input.environment()).palette().surface()))
                .bind(StyleKey.FOREGROUND, () -> Theme.from(input.environment()).palette().textPrimary())
                .bind(StyleKey.BORDER_COLOR, () -> Theme.from(input.environment()).palette().border())
                .pseudo(PseudoState.FOCUS_WITHIN, focused -> focused.bind(StyleKey.BORDER_COLOR,
                        () -> Theme.from(input.environment()).palette().accent())));
        return input;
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

    /// Selectable filter chip view delegating presentation and accessibility to standard {@link Tag}.
    @NotNullByDefault
    record FilterChip(ReadableSignal<Boolean> selected, String label, Runnable action,
                      @Nullable String tag) implements View {
        /// Creates a selectable chip backed by {@link Tag} without an explicit test tag.
        FilterChip(ReadableSignal<Boolean> selected, String label, Runnable action) {
            this(selected, label, action, null);
        }

        /// Returns a copy carrying an automation test tag.
        FilterChip testTag(String value) {
            return new FilterChip(selected, label, action, value);
        }

        /// Builds the underlying selectable {@link Tag}.
        @Override
        public WidgetSource build(BuildContext cx) {
            var spec = selectableTag(selected, label, action);
            return tag != null ? spec.testTag(tag) : spec;
        }
    }

    /// Left-rail navigation item spec with icon, active selection pill, and inline-start accent bar.
    @NotNullByDefault
    record NavItem(ReadableSignal<Boolean> selected, GalleryIcons.Icon icon, String label, Runnable action,
                   @Nullable String tag) implements WidgetSpec {
        /// Materializes a Button backed by the reactive sidebar navigation skin.
        @Override
        public Widget materialize() {
            var button = Button.of(label, action);
            button.semanticName(label);
            if (tag != null) button.testTag(tag);
            button.skin(new Skin(this));
            button.style(s -> s
                    .bind(StyleKey.BACKGROUND, () -> {
                        boolean active = Boolean.TRUE.equals(selected.get());
                        var theme = Theme.from(button.environment());
                        var p = theme.palette();
                        if (isFluent2(theme)) return Brush.solid(active ? p.surfaceHover() : Color.TRANSPARENT);
                        return Brush.solid(active ? p.selectionFill() : Color.TRANSPARENT);
                    })
                    .bind(StyleKey.FOREGROUND, () -> {
                        boolean active = Boolean.TRUE.equals(selected.get());
                        var theme = Theme.from(button.environment());
                        var p = theme.palette();
                        if (isFluent2(theme)) return p.textPrimary();
                        return active ? p.textPrimary() : p.textSecondary();
                    }));
            return button;
        }

        /// Sidebar item skin preserving focus across selection changes and supporting vertical scripts.
        @NotNullByDefault
        private static final class Skin implements ControlSkin<Button> {
            /// Owning configuration.
            private final NavItem owner;
            /// Cached label shaping snapshot from the latest measure pass.
            private @Nullable TextLayoutResult layout;
            /// Reused text layout engine.
            private final TextLayoutEngine textEngine = new TextLayoutEngine();
            /// Weight used when shaping the cached label.
            private float cachedWeight = -1f;
            /// Fallback font chain used when shaping the cached label.
            private @Nullable FontFallbackChain cachedFonts;

            /// Binds the skin to its navigation item descriptor.
            Skin(NavItem owner) {
                this.owner = owner;
            }

            /// Splash clipped to the navigation pill, including on the selected page.
            private final M3Ripple ripple = new M3Ripple();

            /// Only Material navigation items use pointer-origin ink.
            @Override
            public void onPointer(Button button, RoutedEventContext<PointerEvent> cx) {
                if (m3Tokens(button.environment()) != null && !button.isDisabled()) {
                    ripple.handlePointer(button, cx);
                } else {
                    ripple.detach();
                }
            }

            /// Releases any held contact when the rail or drawer closes.
            @Override
            public void uninstall(Button button) {
                ripple.detach();
            }

            /// Shapes the label using the environment font chain and requested weight.
            private TextLayoutResult shape(Button c, float weight) {
                var env = c.environment();
                var chain = env.get(TextWidget.FONTS);
                cachedFonts = chain;
                var style = TextStyle.builder(chain, Theme.from(env).fontSize(ControlSize.M))
                        .variations(List.of(VariationSetting.weight(weight))).build();
                var limits = new TextLayoutConstraints(Float.POSITIVE_INFINITY,
                        env.get(Environment.WRITING_MODE), env.get(Environment.TEXT_DIRECTION),
                        TextAlign.START, 0, 64);
                return textEngine.layout(TextParagraph.of(owner.label, style), limits);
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
                float block = Math.max(34f, theme.height(ControlSize.M) + 2f);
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
                float block = Math.max(34f, theme.height(ControlSize.M) + 2f);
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
                @Nullable var tokens = m3Tokens(env);
                boolean fluent = isFluent2(theme);
                float radius = tokens != null ? Math.min(box.width(), box.height()) / 2f : fluent ? 4f : 8f;
                var pill = RoundedRect.of(box.x(), box.y(), box.width(), box.height(), radius);
                if (tokens != null) {
                    var colors = tokens.colors();
                    if (active) {
                        canvas.fillRoundedRect(pill, Brush.solid(colors.secondaryContainer()));
                        if (theme.appearance() == ThemeAppearance.HIGH_CONTRAST) {
                            canvas.strokeRoundedRect(pill, 1f, Brush.solid(colors.outline()));
                        }
                    }
                    if (!disabled) {
                        var ink = active ? colors.onSecondaryContainer() : colors.onSurface();
                        boolean focused = (mask & PseudoState.FOCUSED.mask()) != 0;
                        float alpha = M3StateLayer.alpha(hover, focused, pressed && !ripple.isVisible(), false);
                        if (alpha > 0f) {
                            canvas.fillRoundedRect(pill, Brush.solid(M3StateLayer.overlayColor(ink, alpha)));
                        }
                        ripple.paint(canvas, box, pill, ink);
                    }
                } else if (fluent) {
                    if (active) {
                        canvas.fillRoundedRect(pill, Brush.solid(pressed ? p.surfaceActive() : p.surfaceHover()));
                        if (theme.appearance() == ThemeAppearance.HIGH_CONTRAST) {
                            canvas.strokeRoundedRect(pill, 1f, Brush.solid(p.accent()));
                        }
                        // Windows 11 NavigationView centered 3dp x 16dp accent pill.
                        var bar = vertical
                                ? RoundedRect.of(
                                        box.centerX() - Math.min(16f, Math.max(6f, box.width() - 12f)) * 0.5f,
                                        box.y() + 3f,
                                        Math.min(16f, Math.max(6f, box.width() - 12f)),
                                        3f, 1.5f)
                                : RoundedRect.of(
                                        rtl ? box.maxX() - 6f : box.x() + 3f,
                                        box.centerY() - Math.min(16f, Math.max(6f, box.height() - 12f)) * 0.5f,
                                        3f,
                                        Math.min(16f, Math.max(6f, box.height() - 12f)),
                                        1.5f);
                        canvas.fillRoundedRect(bar, Brush.solid(p.accent()));
                    } else if (pressed) {
                        canvas.fillRoundedRect(pill, Brush.solid(p.surfaceActive()));
                    } else if (hover) {
                        canvas.fillRoundedRect(pill, Brush.solid(p.surfaceHover()));
                    }
                } else if (active) {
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
                var iconColor = fluent ? (disabled ? p.textDisabled() : p.textPrimary())
                        : active && tokens != null && !disabled ? tokens.colors().onSecondaryContainer()
                        : disabled ? p.textDisabled() : active ? p.accent() : p.textSecondary();
                var textColor = fluent ? (disabled ? p.textDisabled() : p.textPrimary())
                        : active && tokens != null && !disabled ? tokens.colors().onSecondaryContainer()
                        : disabled ? p.textDisabled() : active ? p.textPrimary() : p.textSecondary();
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
}
