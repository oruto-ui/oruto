package org.glavo.oruto.example.gallery;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.geometry.RoundedRect;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.IntSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.animation.LayoutAnimationSpec;
import org.glavo.oruto.core.animation.PresenceTransition;
import org.glavo.oruto.core.animation.SharedElementKey;
import org.glavo.oruto.core.animation.SpringSpec;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.Button;
import org.glavo.oruto.core.control.ControlSkin;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.style.PseudoState;
import org.glavo.oruto.core.widgets.Alignment;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.CrossAxisAlignment;
import org.glavo.oruto.core.widgets.FlexWidget;
import org.glavo.oruto.core.widgets.FlexDirection;
import org.glavo.oruto.core.widgets.FlexLayoutData;
import org.glavo.oruto.core.widgets.StackWidget;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.scene.Brush;
import org.glavo.oruto.scene.Canvas;
import org.glavo.oruto.scene.FillRule;
import org.glavo.oruto.scene.Gradient;
import org.glavo.oruto.scene.Path;
import org.glavo.oruto.widgets.ActionButtonWidget;
import org.glavo.oruto.theme.ControlVariant;
import org.glavo.oruto.theme.Theme;
import org.jetbrains.annotations.NotNullByDefault;

import java.util.ArrayList;

/// Interactive layout, presence and cross-tree animation examples for all gallery hosts.
@NotNullByDefault
final class DeclarativeMotionShowcase {
    /// Shared timing for newly added and departing cards.
    private static final PresenceTransition PRESENCE = PresenceTransition.fade()
            .combinedWith(PresenceTransition.scale(.88f));
    /// The stage accommodates up to five cards in either direction.
    private static final int LIMIT = 5;
    /// Supplies the labels for this visit.
    private final GalleryState gallery;
    /// Stable mounts whose positions change as a group.
    private final ArrayList<Widget> cards = new ArrayList<>();
    /// Count of card roots in the live tree, excluding departing snapshots.
    private final IntSignal count = Signal.ofInt(4);
    /// The same flex container handles both arrangements.
    private final FlexWidget grid = FlexWidget.create(FlexDirection.ROW).gap(8);
    /// Current arrangement.
    private boolean vertical;
    /// Adds a fresh mount.
    private final ActionButtonWidget add;
    /// Removes the last card.
    private final ActionButtonWidget remove;
    /// Changes between independently built thumbnail and detail trees.
    private final StackWidget stage = StackWidget.create().alignment(Alignment.CENTER);
    /// Stays outside the shared element so it can reverse an in-flight transition.
    private final ActionButtonWidget back;

    /// Initializes the four cards and thumbnail route.
    DeclarativeMotionShowcase(GalleryState gallery) {
        this.gallery = gallery;
        var m = gallery.messages();
        add = command(m.grDeclAdd(), "motion-add", () -> edit(true));
        remove = command(m.grDeclRemove(), "motion-remove", () -> edit(false));
        back = command(m.back(), "motion-back", () -> stage.withAnimation(SpringSpec.SNAPPY, this::thumbnails));
        for (int i = 0; i < count.peek(); i++) cards.add(card(i, false));
        grid.children(cards.toArray(Widget[]::new));
        thumbnails();
    }

    /// Keeps the two stages fixed while their contents move.
    Widget view() {
        var m = gallery.messages();
        var live = GalleryComponents.boundText(gallery.theme, () -> m.grDeclLive(count.get()), 13, 600, false)
                .maxLines(1).materialize();
        live.testTag("motion-live");
        var toggle = command(m.grDeclToggle(), "motion-axis", () -> grid.withAnimation(SpringSpec.SMOOTH, () -> {
            vertical = !vertical;
            grid.direction(vertical ? FlexDirection.COLUMN : FlexDirection.ROW);
        }));
        var notes = (BoxWidget) GalleryComponents.subtlePanel(gallery.theme,
                GalleryComponents.text(gallery.theme, m.grDeclDescription(), 13, 400, false)).materialize();
        notes.height(0).clipContent(true);
        notes.animateLayout(LayoutAnimationSpec.boundsClip(SpringSpec.SMOOTH));
        notes.testTag("motion-notes");
        var open = Signal.ofBoolean(false);
        var explain = command(m.grDeclExplain(), "motion-explain", () -> notes.withAnimation(SpringSpec.SMOOTH, () -> {
            open.set(!open.peek());
            notes.height(open.peek() ? 78 : 0);
        }));
        explain.bindLabel(() -> (open.get() ? "− " : "+ ") + m.grDeclExplain());
        var commands = row().children(FlexLayoutData.grow(2).applyTo(toggle), FlexLayoutData.grow(1).applyTo(add),
                FlexLayoutData.grow(1).applyTo(remove), FlexLayoutData.grow(1).applyTo(explain));
        var reflow = GalleryComponents.subtlePanel(gallery.theme,
                () -> BoxWidget.create().height(176).child(StackWidget.create().alignment(Alignment.CENTER).children(grid)))
                .materialize();
        var shared = GalleryComponents.subtlePanel(gallery.theme,
                () -> column().children(
                        GalleryComponents.sectionHeader(gallery.theme, m.grDeclLandscapes(), null, () -> back).materialize(),
                        BoxWidget.create().height(134).child(stage)))
                .materialize();
        var examples = row().children(FlexLayoutData.grow(1).applyTo(reflow), FlexLayoutData.grow(1).applyTo(shared));
        return GalleryComponents.surfaceCard(() -> column().children(
                GalleryComponents.sectionHeader(gallery.theme, m.grDeclTitle(), m.grDeclHelp(), () -> live).materialize(),
                commands, examples, notes)).materialize();
    }

    /// A row of controls or equal-width examples.
    private static FlexWidget row() {
        return FlexWidget.create(FlexDirection.INLINE).gap(10).crossAxisAlignment(CrossAxisAlignment.CENTER);
    }

    /// Fills the available inline space.
    private static FlexWidget column() {
        return FlexWidget.create(FlexDirection.BLOCK).gap(10).crossAxisAlignment(CrossAxisAlignment.STRETCH);
    }

    /// Adds a consistent, keyboard-accessible command.
    private static ActionButtonWidget command(String title, String tag, Runnable action) {
        var button = ActionButtonWidget.of(title, action).variant(ControlVariant.SECONDARY);
        button.testTag(tag);
        return button;
    }

    /// Publishes the new live count in the same transaction as the structural edit.
    private void edit(boolean insert) {
        grid.withAnimation(SpringSpec.SMOOTH, () -> {
            if (insert) cards.add(card(cards.size(), true));
            else cards.removeLast();
            grid.children(cards.toArray(Widget[]::new));
            count.set(cards.size());
            add.disabled(cards.size() == LIMIT);
            remove.disabled(cards.size() == 1);
        });
    }

    /// Each card keeps its identity across reflows. Only user additions animate on entry.
    private static Widget card(int index, boolean entering) {
        int pigment = switch (index) {
            case 0 -> 0xff325bd8;
            case 1 -> 0xff6547bf;
            case 2 -> 0xffa23468;
            case 3 -> 0xffae4820;
            default -> 0xff08756a;
        };
        var number = TextWidget.of(Integer.toString(index + 1));
        number.style(s -> s.fontSize(14).fontWeight(700).foreground(Color.WHITE));
        var card = BoxWidget.create().size(48, 28).style(s -> s.rounded(7).bg(Color.argb8(pigment)))
                .child(StackWidget.create().alignment(Alignment.CENTER).children(number));
        card.testTag("motion-card-" + index);
        card.animateLayout(LayoutAnimationSpec.implicitPosition());
        card.transition(entering ? PRESENCE : null, PRESENCE);
        return card;
    }

    /// Builds new mounts so a return trip exercises snapshot pairing even during an interrupted flight.
    private void thumbnails() {
        back.disabled(true);
        stage.children(row().children(landscape(0, false), landscape(1, false), landscape(2, false)));
    }

    /// The hero and its thumbnail share a key and illustration, but no live control state.
    private Widget landscape(int index, boolean detail) {
        var m = gallery.messages();
        String title = switch (index) {
            case 0 -> m.grDeclDawn();
            case 1 -> m.grDeclLagoon();
            default -> m.grDeclDusk();
        };
        var button = Button.of(detail ? m.back() : title, () -> stage.withAnimation(SpringSpec.SNAPPY, () -> {
            if (detail) thumbnails();
            else {
                stage.children(landscape(index, true));
                back.disabled(false);
            }
        }));
        button.skin(new Landscape(index, detail));
        button.testTag(detail ? "motion-hero" : "motion-tile-" + index);
        button.sharedElement(SharedElementKey.of("gallery-hero", index));
        return button;
    }

    /// Resolution-independent landscape postcards with three distinct palettes.
    @NotNullByDefault
    private record Landscape(int index, boolean detail) implements ControlSkin<Button> {
        /// Fits a panoramic hero or a compact thumbnail into the same stage.
        @Override public LayoutMetrics measure(Button button, LayoutContext cx, BoxConstraints limits) {
            var size = limits.constrain(detail ? new Size(268, 126) : new Size(90, 78));
            return LayoutMetrics.of(size.width(), size.height());
        }

        /// Paints the sky and overlapping ridges in normalized coordinates.
        @Override public void paint(Button button, Canvas canvas, Rect box, float scale) {
            if (box.isEmpty()) return;
            int sky = index == 0 ? 0xffbe5571 : index == 1 ? 0xff178ca4 : 0xff34377a;
            int horizon = index == 0 ? 0xffffda94 : index == 1 ? 0xffb3f4dc : 0xffed9caa;
            int ridge = index == 0 ? 0xff72394c : index == 1 ? 0xff134460 : 0xff333051;
            float w = box.width(), h = box.height();
            var frame = RoundedRect.of(0, 0, w, h, 10);
            canvas.withClip(frame, c -> {
                c.fillRect(box, Gradient.linear(0, 0, 0, h, Color.argb8(sky), Color.argb8(horizon)));
                c.fillCircle(w * (.25f + index * .24f), h * .36f, h * .15f, Brush.solid(Color.argb8(0xfffff0c5)));
                var peaks = Path.builder();
                peaks.moveTo(0, h);
                peaks.lineTo(0, h * .66f);
                peaks.lineTo(w * .26f, h * .36f);
                peaks.lineTo(w * .56f, h * .73f);
                peaks.lineTo(w * .8f, h * .48f);
                peaks.lineTo(w, h * .65f);
                peaks.lineTo(w, h);
                peaks.lineTo(0, h);
                c.fillPath(peaks.build(), FillRule.NON_ZERO, Brush.solid(Color.argb8((ridge & 0xffffff) | 0x8c000000)));
                c.fillCircle(w * .15f, h * .7f + w, w, Brush.solid(Color.argb8(ridge)));
                c.fillCircle(w * .95f, h * .57f + w, w, Brush.solid(Color.argb8(0xff18293d)));
            });
            if ((button.pseudoStateMask() & (PseudoState.HOVERED.mask() | PseudoState.FOCUS_VISIBLE.mask())) != 0) {
                canvas.strokeRoundedRect(frame, 3, Brush.solid(Theme.from(button.environment()).palette().accent()));
            }
        }
    }
}
