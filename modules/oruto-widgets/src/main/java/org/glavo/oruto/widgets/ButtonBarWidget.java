package org.glavo.oruto.widgets;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.glavo.oruto.core.CommitPhase;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.BuildContext;
import org.glavo.oruto.core.component.Component;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.focus.FocusScopeConfig;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.IntrinsicKind;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexItemWidget;
import org.glavo.oruto.core.widgets.MainAxisAlignment;
import org.glavo.oruto.theme.ActionRole;
import org.glavo.oruto.theme.PlatformEtiquette;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Platform-aware multi-role button bar separating leading and trailing action groups.
@NotNullByDefault
public final class ButtonBarWidget extends Component {
    /// Default minimum width ensuring short labels align evenly with wider captions.
    public static final float DEFAULT_MIN_BUTTON_WIDTH = 72f;
    /// Default spacing between neighboring buttons.
    public static final float DEFAULT_GAP = 10f;

    /// Immutable action descriptors.
    private final @Unmodifiable List<ButtonBarItem> items;
    /// Minimum button width in logical pixels.
    private float minButtonWidth = DEFAULT_MIN_BUTTON_WIDTH;
    /// Inter-button spacing in logical pixels.
    private float gap = DEFAULT_GAP;
    /// Optional button id or role requested to receive auto-focus when entering a dialog.
    private @Nullable String autoFocusId;
    /// Whether the cancel role button should receive automatic initial focus.
    private boolean autoFocusCancel;
    /// Materialized buttons in visual order (leading then trailing).
    private @Unmodifiable List<ActionButtonWidget> orderedButtons = List.of();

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

    /// Returns the materialized buttons in rendered visual order (leading followed by trailing).
    public @Unmodifiable List<ActionButtonWidget> orderedButtons() {
        return orderedButtons;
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
        var slot = new ContainerWidget() {
            { children(button); }
            @Override public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
                float minW = Math.min(Math.max(limits.minWidth(), floor), limits.maxWidth());
                var c = new BoxConstraints(minW, limits.maxWidth(), limits.minHeight(), limits.maxHeight());
                var m = cx.layout(button, c);
                cx.place(button, 0, 0);
                return m;
            }
            @Override public float computeIntrinsic(org.glavo.oruto.core.layout.IntrinsicContext cx,
                                                    IntrinsicKind kind, float crossExtent) {
                float inner = cx.intrinsic(button);
                return (kind == IntrinsicKind.MIN_INLINE || kind == IntrinsicKind.MAX_INLINE)
                        ? Math.max(inner, floor) : inner;
            }
        };
        return slot;
    }

    @Override
    protected Widget build(BuildContext cx) {
        var etiquette = cx.environment().get(PlatformEtiquette.KEY);
        var partitioned = etiquette.partitionActions(items, ButtonBarItem::role);
        var children = new ArrayList<Widget>(items.size() + 1);
        var rendered = new ArrayList<ActionButtonWidget>(items.size());
        for (var item : partitioned.leading()) {
            var button = createButton(cx, item);
            rendered.add(button);
            children.add(wrapMinWidth(button));
        }
        if (!partitioned.leading().isEmpty() && !partitioned.trailing().isEmpty()) {
            children.add(FlexItemWidget.grow(1f).applyTo(BoxWidget.create()));
        }
        for (var item : partitioned.trailing()) {
            var button = createButton(cx, item);
            rendered.add(button);
            children.add(wrapMinWidth(button));
        }
        orderedButtons = List.copyOf(rendered);
        var alignment = partitioned.leading().isEmpty() ? MainAxisAlignment.END : MainAxisAlignment.START;
        return FlexWidget.create(FlexDirection.INLINE)
                .gap(gap)
                .crossAxisAlignment(CrossAxisAlignment.CENTER)
                .mainAxisAlignment(alignment)
                .children(children.toArray(Widget[]::new));
    }
}
