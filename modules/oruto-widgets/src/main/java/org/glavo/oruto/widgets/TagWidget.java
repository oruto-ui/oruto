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
    private @Nullable ReadableSignal<Boolean> selected;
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
        this.selected = selected;
        toggle = onToggle;
        focusable(true);
        return this;
    }
    public TagWidget selectable(boolean initialSelected, Consumer<Boolean> onToggle) {
        var local = Signal.of(initialSelected);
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
        // Selection can add a leading checkmark to the skin's preferred size.
        if (selected != null) watchLayout(selected::get);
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

    @NotNullByDefault
    private static final class Skin implements ControlSkin<TagWidget> {
        private @Nullable TextLayoutResult label;

        @Override public LayoutMetrics measure(TagWidget c, LayoutContext cx, BoxConstraints limits) {
            label = c.labelLayout(c.label, c.size);
            float span = label == null ? 7 * c.label.length() : c.advance(label);
            return c.preferred(limits, span + 16 + (c.icon == null ? 0 : 18) + (c.remove == null ? 0 : 18),
                    c.theme().height(c.size));
        }

        private Rect close(TagWidget c, Rect b) {
            float span = Math.min(c.length(b), 24);
            return c.slot(b, c.length(b) - span, span, c.vertical() ? b.width() : b.height());
        }

        @Override public @Unmodifiable List<SubPart> subParts(TagWidget c, Rect bounds) {
            return c.remove == null ? List.of() : List.of(new SubPart(REMOVE, close(c, bounds), true, false,
                    SemanticRole.BUTTON, "Remove " + c.label, null, null, null));
        }

        @Override public void paint(TagWidget c, Canvas canvas, Rect box, float scale) {
            var theme = c.theme();
            var p = theme.palette();
            boolean disabled = c.isEffectivelyDisabled();
            var tone = c.checked() ? Tone.ACCENT : c.tone;
            var ink = disabled ? p.textDisabled() : c.checked() ? p.onAccent() : ToneColors.accentColor(tone, p);
            var shape = RoundedRect.of(box.x(), box.y(), box.width(), box.height(), 6);
            canvas.fillRoundedRect(shape, Brush.solid(disabled ? p.surfaceSubtle() : c.checked() ? p.accent()
                    : c.state(PseudoState.HOVERED) ? p.surfaceHover() : ToneColors.softFill(tone, theme)));
            canvas.strokeRoundedRect(shape, 1, Brush.solid(disabled ? p.borderSubtle() : ToneColors.softBorder(tone, theme)));
            var body = c.slot(box, 0, Math.max(0, c.length(box) - (c.remove == null ? 0 : 24)),
                    c.vertical() ? box.width() : box.height());
            canvas.withClip(body, clip -> {
                if (c.icon != null) VectorIcons.paint(clip, c.icon, c.slot(box, 8, 14, 14), ink, 1.5f);
                c.text(clip, box, c.icon == null ? 8 : 26, label, ink);
            });
            if (c.remove != null) {
                var r = close(c, box);
                var icon = new Rect(r.centerX() - 6, r.centerY() - 6, 12, 12);
                if (!disabled && (c.partPseudoStateMask(REMOVE) & PseudoState.HOVERED.mask()) != 0)
                    canvas.fillCircle(r.centerX(), r.centerY(), 9, Brush.solid(c.checked() ? p.accentActive() : p.surfaceActive()));
                VectorIcons.paint(canvas, StandardIcon.CLOSE, icon, ink, 1.5f);
                c.ring(canvas, icon, 4, REMOVE);
            }
            c.ring(canvas, box, 6, null);
        }
    }
}
