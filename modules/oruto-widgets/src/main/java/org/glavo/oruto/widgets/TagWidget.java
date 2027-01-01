package org.glavo.oruto.widgets;

import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.core.control.*;
import org.glavo.oruto.core.input.*;
import org.glavo.oruto.core.layout.*;
import org.glavo.oruto.core.semantics.*;
import org.glavo.oruto.scene.*;
import org.glavo.oruto.text.*;
import org.glavo.oruto.widgets.icon.*;
import org.glavo.oruto.theme.*;
import org.glavo.oruto.base.reactive.*;
import org.glavo.oruto.core.style.PseudoState;
import java.util.List;
import java.util.function.Consumer;
import org.jetbrains.annotations.*;

/// An optional checkbox with a separate, accessible remove target.
@NotNullByDefault
public final class TagWidget extends FormControl<TagWidget> {
    private static final PartId REMOVE = PartId.of("remove");
    private final String label;
    private final Tone tone;
    private ControlSize size = ControlSize.S;
    private @Nullable StandardIcon icon;
    private @Nullable Runnable remove;
    private @Nullable org.glavo.oruto.base.reactive.ReadableBooleanSignal selected;
    private Consumer<Boolean> toggle = ignored -> {};

    private TagWidget(String label, Tone tone) {
        super(new Skin());
        this.label = label;
        this.tone = tone;
        semanticName(label);
        focusable(false);
    }

    public static TagWidget of(String label) { return of(label, Tone.NEUTRAL); }
    public static TagWidget of(String label, Tone tone) { return new TagWidget(label, tone); }
    public TagWidget leadingIcon(@Nullable StandardIcon icon) { this.icon = icon; return this; }
    public TagWidget size(ControlSize value) { size = value; return this; }
    public TagWidget selectable(ReadableSignal<Boolean> selected, Consumer<Boolean> onToggle) {
        java.util.Objects.requireNonNull(selected, "selected");
        return selectable(new org.glavo.oruto.base.reactive.ReadableBooleanSignal() {
            @Override public boolean get() { return selected.get(); }
            @Override public boolean peek() { return selected.peek(); }
        }, onToggle);
    }

    /// Enables selectable toggle behavior bound to an unboxed primitive boolean signal.
    public TagWidget selectable(org.glavo.oruto.base.reactive.ReadableBooleanSignal selected, Consumer<Boolean> onToggle) {
        this.selected = java.util.Objects.requireNonNull(selected, "selected");
        toggle = java.util.Objects.requireNonNull(onToggle, "onToggle");
        focusable(true);
        return this;
    }
    public TagWidget selectable(boolean initialSelected, Consumer<Boolean> onToggle) {
        var local = Signal.ofBoolean(initialSelected);
        return selectable(local, value -> {
            local.set(value);
            onToggle.accept(value);
        });
    }
    public TagWidget removable(Runnable onRemove) {
        remove = onRemove;
        focusable(true);
        return this;
    }

    /// Tag caption.
    public String label() { return label; }

    /// Semantic color family.
    public Tone tone() { return tone; }

    /// Requested tag size.
    public ControlSize size() { return size; }

    /// Whether this tag supports selection.
    public boolean isSelectable() { return selected != null; }

    /// Current selection state.
    public boolean isSelected() { return checked(); }

    /// Whether a remove action is available.
    public boolean isRemovable() { return remove != null; }

    /// Optional leading icon.
    public @Nullable StandardIcon icon() { return icon; }

    /// Stable target for the remove action when the tag is removable.
    public PartId removePart() { return REMOVE; }

    private boolean checked() { return selected != null && selected.peek(); }

    @Override protected void onMount() {
        super.onMount();
        // Selection can add a leading checkmark to the skin's preferred size and toggles CHECKED semantics.
        if (selected != null) {
            watchLayout(selected::get);
            watchSemantics(mountScope(), selected::get);
        }
    }
    @Override public boolean hasDynamicHitGeometry() { return false; }
    @Override public SemanticRole semanticRole() {
        return selected == null ? SemanticRole.TEXT : SemanticRole.CHECKBOX;
    }
    @Override public int semanticFlags(@Nullable PartId part) {
        return part == null && checked() ? SemanticFlag.CHECKED.mask() : 0;
    }
    @Override void activate(@Nullable PartId part) {
        if (part == REMOVE && remove != null) remove.run();
        else if (selected != null) toggle.accept(!checked());
    }
    @Override boolean navigate(PhysicalKey key, @Nullable PartId part) {
        if (remove == null || key != PhysicalKey.DELETE && key != PhysicalKey.BACKSPACE) return false;
        remove.run();
        return true;
    }

    /// Selectable tag with an independent round removal affordance.
    @NotNullByDefault
    private static final class Skin implements ControlSkin<TagWidget> {
        /// Label for the current control size.
        private @Nullable TextLayoutResult caption;

        /// Reserves the trailing target separately from the label.
        @Override public LayoutMetrics measure(TagWidget c, LayoutContext cx, BoxConstraints limits) {
            caption = SkinDrawing.label(c, c.label, c.size, 400);
            float width = SkinDrawing.advance(c, caption, c.label)
                    + (c.icon == null ? 0 : 20) + (c.isRemovable() ? 36 : 16);
            return SkinDrawing.measureBox(c, limits, width, c.theme().height(c.size));
        }

        /// Returns the trailing part in both physical orientations.
        private Rect close(TagWidget c, Rect b) {
            float width = Math.min(SkinDrawing.length(c, b), 24);
            return SkinDrawing.slot(c, b, SkinDrawing.length(c, b) - width, width, SkinDrawing.thickness(c, b));
        }

        /// Projects a keyboard-accessible remove button when present.
        @Override public @Unmodifiable List<SubPart> subParts(TagWidget c, Rect b) {
            return c.isRemovable() ? List.of(new SubPart(c.removePart(), close(c, b), true, false,
                    SemanticRole.BUTTON, "Remove " + c.label, null, null, null)) : List.of();
        }

        /// Highlights selection and removal independently.
        @Override public void paint(TagWidget c, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            var p = c.theme().palette();
            boolean disabled = c.isEffectivelyDisabled();
            var ink = disabled ? p.textDisabled() : c.isSelected() ? p.textPrimary() : SkinDrawing.tone(c.tone, p);
            var fill = disabled ? p.surfaceSubtle() : c.isSelected() ? p.selectionFill()
                    : c.isSelectable() && c.hasPseudoState(PseudoState.HOVERED) ? p.surfaceHover() : p.surface();
            canvas.fillRoundedRect(SkinDrawing.rounded(box, 8), Brush.solid(fill));
            SkinDrawing.border(canvas, box, 8, 1, disabled ? p.borderSubtle() : c.isSelected() ? p.accent() : p.border());
            var body = SkinDrawing.slot(c, box, 0, Math.max(0, SkinDrawing.length(c, box) - (c.isRemovable() ? 24 : 0)),
                    SkinDrawing.thickness(c, box));
            canvas.withClip(body, clip -> {
                if (c.icon != null) VectorIcons.paint(clip, c.icon, SkinDrawing.slot(c, body, 8, 14, 14), ink, 1.5f);
                SkinDrawing.text(c, clip, body, c.icon == null ? 8 : 28, caption, ink);
            });
            if (c.isRemovable()) {
                var area = close(c, box);
                var icon = new Rect(area.centerX() - 6, area.centerY() - 6, 12, 12);
                if (!disabled && c.hasPartPseudoState(c.removePart(), PseudoState.HOVERED)) {
                    canvas.fillCircle(area.centerX(), area.centerY(), 9, Brush.solid(p.surfaceActive()));
                }
                VectorIcons.paint(canvas, StandardIcon.CLOSE, icon, ink, 1.6f);
                DefaultSkinDrawing.focus(c, canvas, area, icon, 6, c.removePart());
            }
            DefaultSkinDrawing.focus(c, canvas, box, box, 8, null);
        }
    }
}
