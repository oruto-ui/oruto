package org.glavo.oruto.widgets;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.SwitchWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusedValues;
import org.glavo.oruto.core.focus.GamepadHint;
import org.glavo.oruto.core.focus.PromptTrigger;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.input.InputModality;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.MainAxisAlignment;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.spi.host.DisplayMedium;
import org.glavo.oruto.theme.Theme;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Contextual footer strip pairing {@link ControllerGlyphWidget} badges with action labels.
/// Automatically collapses to {@code 0x0} with zero active tickers outside gamepad modality when configured.
@NotNullByDefault
public final class GamepadPromptBarWidget extends Component {
    /// True when reading merged {@link FocusedValues#GAMEPAD_HINTS} from the owning focus manager.
    private final boolean automatic;
    /// Explicit hints signal when not in automatic mode.
    private final @Nullable ReadableSignal<@Unmodifiable List<GamepadHint>> explicitHints;
    /// Live merged hints populated in {@link #onMount()} for automatic mode.
    private @Nullable ReadableSignal<@Nullable @Unmodifiable List<GamepadHint>> focusedHints;
    /// Collapses to zero extent outside {@link InputModality#GAMEPAD}.
    private boolean autoHideWhenNotGamepad = true;
    /// Horizontal gap between prompt items in dp.
    private float gap = 16f;
    /// Horizontal distribution of prompt items.
    private MainAxisAlignment alignment = MainAxisAlignment.START;
    /// Cached visibility flag evaluated during layout.
    private boolean visible;

    /// Creates a prompt bar driven either automatically by focused values or by an explicit signal.
    private GamepadPromptBarWidget(boolean automatic,
                                   @Nullable ReadableSignal<@Unmodifiable List<GamepadHint>> explicitHints) {
        this.automatic = automatic;
        this.explicitHints = explicitHints;
        focusable(false);
        hitTestPolicy(HitTestPolicy.PASSTHROUGH);
    }

    /// Creates a bar displaying merged {@link FocusedValues#GAMEPAD_HINTS} from the active focus chain.
    public static GamepadPromptBarWidget automatic() {
        return new GamepadPromptBarWidget(true, null);
    }

    /// Creates a bar displaying a fixed immutable list of hints.
    public static GamepadPromptBarWidget of(List<GamepadHint> hints) {
        return of(Signal.of(List.copyOf(Objects.requireNonNull(hints, "hints"))));
    }

    /// Creates a bar displaying a reactive list of hints.
    public static GamepadPromptBarWidget of(ReadableSignal<@Unmodifiable List<GamepadHint>> hints) {
        return new GamepadPromptBarWidget(false, Objects.requireNonNull(hints, "hints"));
    }

    /// Controls whether the bar collapses to {@code 0x0} outside {@link InputModality#GAMEPAD} (default {@code true}).
    public GamepadPromptBarWidget autoHideWhenNotGamepad(boolean enabled) {
        checkMutation();
        if (this.autoHideWhenNotGamepad != enabled) {
            this.autoHideWhenNotGamepad = enabled;
            markDirty(DirtyDomain.LAYOUT);
        }
        return this;
    }

    /// Returns whether the bar auto-hides outside gamepad modality.
    public boolean autoHideWhenNotGamepad() {
        return autoHideWhenNotGamepad;
    }

    /// Sets horizontal spacing between hint items in dp.
    public GamepadPromptBarWidget gap(float value) {
        checkMutation();
        if (!Float.isFinite(value) || value < 0f) {
            throw new IllegalArgumentException("Gap must be finite and non-negative: " + value);
        }
        if (Float.compare(this.gap, value) != 0) {
            this.gap = value;
            markDirty(DirtyDomain.LAYOUT);
        }
        return this;
    }

    /// Sets horizontal alignment of hint items within the bar.
    public GamepadPromptBarWidget alignment(MainAxisAlignment value) {
        checkMutation();
        this.alignment = Objects.requireNonNull(value, "value");
        markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Resolves and caches the runtime-bound focused hints signal when mounted in automatic mode.
    private @Nullable ReadableSignal<@Nullable @Unmodifiable List<GamepadHint>> ensureFocusedHints() {
        if (focusedHints == null && isMounted()) {
            focusedHints = runtime().focusManager().focusedValueSignal(FocusedValues.GAMEPAD_HINTS);
        }
        return focusedHints;
    }

    /// Resolves the current hint snapshot without subscribing.
    public @Unmodifiable List<GamepadHint> currentHints() {
        if (automatic) {
            @Nullable var src = ensureFocusedHints();
            if (src == null) return List.of();
            @Nullable var list = src.peek();
            return list == null ? List.of() : list;
        }
        assert explicitHints != null;
        return explicitHints.peek();
    }

    /// Binds to the focus manager when mounted in automatic mode and watches modality/hints for layout.
    @Override
    protected void onMount() {
        if (automatic) {
            ensureFocusedHints();
        }
        super.onMount();
        watchLayout(() -> {
            if (autoHideWhenNotGamepad) {
                environment().get(Environment.INPUT_MODALITY);
            }
            if (automatic) {
                @Nullable var src = ensureFocusedHints();
                if (src != null) src.get();
            } else if (explicitHints != null) {
                explicitHints.get();
            }
        });
    }

    /// Clears the runtime-bound signal reference on unmount.
    @Override
    protected void onUnmount() {
        focusedHints = null;
        super.onUnmount();
    }

    /// Returns whether the bar should currently occupy space and render.
    private boolean shouldShow() {
        if (autoHideWhenNotGamepad && environment().get(Environment.INPUT_MODALITY) != InputModality.GAMEPAD) {
            return false;
        }
        return !currentHints().isEmpty();
    }

    /// Builds the prompt strip content reactive to hint changes.
    @Override
    protected Widget build(BuildContext cx) {
        var source = Signal.computed(() -> {
            if (automatic) {
                @Nullable var src = ensureFocusedHints();
                @Nullable var list = src == null ? null : src.get();
                return list == null ? List.<GamepadHint>of() : list;
            }
            assert explicitHints != null;
            return explicitHints.get();
        });
        return SwitchWidget.of(source, this::buildStrip);
    }

    /// Builds a horizontal strip of glyph + label items for the supplied hints.
    private Widget buildStrip(@Unmodifiable List<GamepadHint> hints) {
        if (hints.isEmpty()) {
            return BoxWidget.create();
        }
        var items = new ArrayList<Widget>(hints.size());
        for (var hint : hints) {
            var glyph = switch (hint.trigger()) {
                case PromptTrigger.Action a -> ControllerGlyphWidget.of(a.action());
                case PromptTrigger.Button b -> ControllerGlyphWidget.of(b.button());
                case PromptTrigger.Axis ax -> ControllerGlyphWidget.of(ax.axis());
            };
            glyph.size(20f);
            var label = TextWidget.of(hint.label());
            label.focusable(false);
            label.style(s -> s.bind(StyleKey.FONT_SIZE, () -> theme().metrics().fontSm())
                    .bind(StyleKey.FOREGROUND, () -> theme().palette().textPrimary()));
            var entry = FlexWidget.create(FlexDirection.INLINE)
                    .gap(6f)
                    .crossAxisAlignment(CrossAxisAlignment.CENTER)
                    .children(glyph, label);
            entry.focusable(false);
            items.add(entry);
        }
        var row = FlexWidget.create(FlexDirection.INLINE)
                .gap(gap)
                .mainAxisAlignment(alignment)
                .crossAxisAlignment(CrossAxisAlignment.CENTER)
                .children(items);
        row.focusable(false);
        row.style(s -> s.set(StyleKey.PADDING_INLINE, 14f)
                .set(StyleKey.PADDING_BLOCK, 7f)
                .bind(StyleKey.BACKGROUND, () -> Brush.solid(
                        isEPaper() ? theme().palette().canvas() : theme().palette().surfaceElevated()))
                .bind(StyleKey.BORDER_COLOR, () -> isEPaper()
                        ? theme().palette().borderStrong() : theme().palette().borderSubtle())
                .borderWidth(1));
        return row;
    }

    /// Collapses cleanly to zero cross/main height (respecting incoming box constraints) when hidden.
    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        visible = shouldShow();
        if (!visible) {
            var collapsed = limits.constrain(new org.glavo.oruto.base.geometry.Size(0f, 0f));
            return LayoutMetrics.of(collapsed.width(), collapsed.height());
        }
        return super.measure(cx, limits);
    }

    /// Exposes children for painting, hit testing, and semantics only while visible.
    @Override
    public @Unmodifiable List<Widget> activeChildren() {
        return visible ? super.activeChildren() : List.of();
    }

    /// Returns the active theme snapshot.
    private Theme theme() {
        return Theme.from(environment());
    }

    /// Returns whether targeting an e-paper medium requiring crisp borders without fills.
    private boolean isEPaper() {
        return environment().get(Environment.DISPLAY_MEDIUM) == DisplayMedium.E_PAPER;
    }
}
