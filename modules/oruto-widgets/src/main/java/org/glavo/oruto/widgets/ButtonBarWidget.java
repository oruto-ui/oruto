package org.glavo.oruto.widgets;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.focus.FocusScopeConfig;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicContext;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.theme.ActionRole;
import org.glavo.oruto.theme.PlatformEtiquette;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Platform-aware multi-role button bar separating leading and trailing action groups.
/// Dynamically reorders materialized buttons in place when {@link Environment#PLATFORM_BEHAVIOR} changes
/// without rebuilding buttons or losing keyboard focus.
@NotNullByDefault
public final class ButtonBarWidget extends Component {
    /// Default minimum width ensuring short labels align evenly with wider captions.
    public static final float DEFAULT_MIN_BUTTON_WIDTH = 72f;
    /// Default spacing between neighboring buttons.
    public static final float DEFAULT_GAP = 10f;

    /// Immutable descriptor paired with its materialized button and sizing wrapper.
    @NotNullByDefault
    private record Entry(ButtonBarItem item, ActionButtonWidget button, Widget slot) {}

    /// Immutable action descriptors.
    private final @Unmodifiable List<ButtonBarItem> items;
    /// Minimum button width in logical pixels.
    private float minButtonWidth = DEFAULT_MIN_BUTTON_WIDTH;
    /// Inter-button spacing in logical pixels.
    private float gap = DEFAULT_GAP;
    /// Optional button id requested to receive auto-focus when entering a dialog.
    private @Nullable String autoFocusId;
    /// Whether the cancel role button should receive automatic initial focus.
    private boolean autoFocusCancel;
    /// Persistent materialized entries created once per mount.
    private @Unmodifiable List<Entry> entries = List.of();
    /// Reactive layout container placing persistent entries in live platform order.
    private @Nullable ContainerWidget barContainer;

    /// Creates a button bar for {@code items}.
    private ButtonBarWidget(List<ButtonBarItem> items) {
        this.items = List.copyOf(Objects.requireNonNull(items, "items"));
    }

    /// Creates a button bar from a list of items.
    public static ButtonBarWidget of(List<ButtonBarItem> items) {
        return new ButtonBarWidget(items);
    }

    /// Creates a button bar from varargs items.
    public static ButtonBarWidget of(ButtonBarItem... items) {
        return new ButtonBarWidget(List.of(Objects.requireNonNull(items, "items")));
    }

    /// Sets the uniform minimum width applied to every button.
    public ButtonBarWidget minButtonWidth(float width) {
        checkMutation();
        if (!(width >= 0f) || !Float.isFinite(width)) {
            throw new IllegalArgumentException("minButtonWidth must be finite and >= 0");
        }
        minButtonWidth = width;
        markDirty(DirtyDomain.LAYOUT);
        if (barContainer != null) barContainer.markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Sets the spacing between neighboring buttons.
    public ButtonBarWidget gap(float value) {
        checkMutation();
        if (!(value >= 0f) || !Float.isFinite(value)) {
            throw new IllegalArgumentException("gap must be finite and >= 0");
        }
        gap = value;
        markDirty(DirtyDomain.LAYOUT);
        if (barContainer != null) barContainer.markDirty(DirtyDomain.LAYOUT);
        return this;
    }

    /// Requests automatic focus on the button whose role is {@link ActionRole#CANCEL}.
    public ButtonBarWidget autoFocusCancel(boolean enabled) {
        checkBeforeMount();
        autoFocusCancel = enabled;
        return this;
    }

    /// Requests automatic focus on the button matching {@code id}.
    public ButtonBarWidget autoFocusItem(@Nullable String id) {
        checkBeforeMount();
        autoFocusId = id;
        return this;
    }

    /// Returns the materialized buttons in live platform visual order (leading followed by trailing).
    public @Unmodifiable List<ActionButtonWidget> orderedButtons() {
        if (entries.isEmpty()) return List.of();
        var etiquette = PlatformEtiquette.from(environment());
        var partitioned = etiquette.partitionActions(entries, e -> e.item().role());
        var result = new ArrayList<ActionButtonWidget>(entries.size());
        for (var e : partitioned.leading()) result.add(e.button());
        for (var e : partitioned.trailing()) result.add(e.button());
        return List.copyOf(result);
    }

    /// Builds a single button from its immutable descriptor and attaches reactive disabled sync.
    private ActionButtonWidget createButton(BuildContext cx, ButtonBarItem item) {
        var button = ActionButtonWidget.of(item.label(), item.onAction() == null ? () -> {} : item.onAction())
                .role(item.role());
        if (item.variantOverride() != null) {
            button.variant(item.variantOverride());
        }
        if (item.disabled() != null) {
            var signal = item.disabled();
            button.disabled(signal.peek());
            cx.scope().effect(() -> {
                boolean isOff = signal.get();
                if (button.isDisabled() != isOff) {
                    Runnable apply = () -> {
                        if (button.isMounted() && button.isDisabled() != isOff) {
                            button.disabled(isOff);
                        }
                    };
                    if (button.isMounted() && cx.runtime().currentPhase() != CommitPhase.IDLE) {
                        cx.runtime().scheduleAfterCommit(apply);
                    } else {
                        apply.run();
                    }
                }
            });
        }
        if (autoFocusId != null && autoFocusId.equals(item.id())) {
            button.focusScope(FocusScopeConfig.autoFocusScope());
        } else if (autoFocusCancel && item.role() == ActionRole.CANCEL && autoFocusId == null) {
            button.focusScope(FocusScopeConfig.autoFocusScope());
        }
        return button;
    }

    /// Wraps a button so it enforces {@link #minButtonWidth} without distorting its natural height.
    private Widget wrapMinWidth(ActionButtonWidget button) {
        if (minButtonWidth <= 0f) return button;
        float floor = minButtonWidth;
        return new ContainerWidget() {
            { children(button); }
            @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
                float minW = Math.min(Math.max(limits.minWidth(), floor), limits.maxWidth());
                var c = new BoxConstraints(minW, limits.maxWidth(), limits.minHeight(), limits.maxHeight());
                var m = cx.layout(button, c);
                cx.place(button, 0, 0);
                return m;
            }
            @Override public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
                float inner = cx.intrinsic(button);
                return (kind == IntrinsicKind.MIN_INLINE || kind == IntrinsicKind.MAX_INLINE)
                        ? Math.max(inner, floor) : inner;
            }
        };
    }

    /// Builds persistent buttons once and reorders them dynamically during layout whenever environment changes.
    @Override
    protected Widget build(BuildContext cx) {
        var built = new ArrayList<Entry>(items.size());
        var slots = new ArrayList<Widget>(items.size());
        for (var item : items) {
            var button = createButton(cx, item);
            var slot = wrapMinWidth(button);
            built.add(new Entry(item, button, slot));
            slots.add(slot);
        }
        entries = List.copyOf(built);
        var container = new ContainerWidget() {
            { children(slots.toArray(Widget[]::new)); }

            @Override
            protected void onMount() {
                super.onMount();
                // Re-run layout when inherited PLATFORM_BEHAVIOR or PlatformEtiquette changes without rebuilding buttons.
                watchLayout(() -> {
                    var env = environment();
                    env.get(Environment.PLATFORM_BEHAVIOR);
                    env.get(PlatformEtiquette.KEY);
                });
            }

            @Override
            public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
                var etiquette = PlatformEtiquette.from(environment());
                var partitioned = etiquette.partitionActions(entries, e -> e.item().role());
                var leading = partitioned.leading();
                var trailing = partitioned.trailing();
                float maxH = 0f;
                float leadW = 0f;
                float trailW = 0f;
                var childConstraints = BoxConstraints.unbounded();
                var leadSizes = new ArrayList<LayoutMetrics>(leading.size());
                for (int i = 0; i < leading.size(); i++) {
                    var m = cx.layout(leading.get(i).slot(), childConstraints);
                    leadSizes.add(m);
                    leadW += m.width() + (i > 0 ? gap : 0f);
                    maxH = Math.max(maxH, m.height());
                }
                var trailSizes = new ArrayList<LayoutMetrics>(trailing.size());
                for (int i = 0; i < trailing.size(); i++) {
                    var m = cx.layout(trailing.get(i).slot(), childConstraints);
                    trailSizes.add(m);
                    trailW += m.width() + (i > 0 ? gap : 0f);
                    maxH = Math.max(maxH, m.height());
                }
                float minSpacing = !leading.isEmpty() && !trailing.isEmpty() ? gap : 0f;
                float naturalW = leadW + minSpacing + trailW;
                var resolved = limits.constrain(new Size(naturalW, maxH));
                float totalW = resolved.width();
                float totalH = resolved.height();

                float x = 0f;
                for (int i = 0; i < leading.size(); i++) {
                    var m = leadSizes.get(i);
                    cx.place(leading.get(i).slot(), x, (totalH - m.height()) * 0.5f);
                    x += m.width() + gap;
                }
                float trailStart = Math.max(x, totalW - trailW);
                float tx = leading.isEmpty() ? Math.max(0f, totalW - trailW) : trailStart;
                for (int i = 0; i < trailing.size(); i++) {
                    var m = trailSizes.get(i);
                    cx.place(trailing.get(i).slot(), tx, (totalH - m.height()) * 0.5f);
                    tx += m.width() + gap;
                }
                return LayoutMetrics.of(resolved.width(), resolved.height());
            }

            @Override
            public float computeIntrinsic(IntrinsicContext cx, IntrinsicKind kind, float crossExtent) {
                if (kind == IntrinsicKind.MIN_BLOCK || kind == IntrinsicKind.MAX_BLOCK) {
                    float maxH = 0f;
                    for (var e : entries) maxH = Math.max(maxH, cx.intrinsic(e.slot()));
                    return maxH;
                }
                float total = 0f;
                for (int i = 0; i < entries.size(); i++) {
                    total += cx.intrinsic(entries.get(i).slot()) + (i > 0 ? gap : 0f);
                }
                return total;
            }
        };
        barContainer = container;
        return container;
    }
}
