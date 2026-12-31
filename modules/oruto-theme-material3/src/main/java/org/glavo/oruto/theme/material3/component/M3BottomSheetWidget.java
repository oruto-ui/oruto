package org.glavo.oruto.theme.material3.component;

import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.glavo.oruto.base.reactive.ReadableSignal;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.input.HitTestPolicy;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.semantics.SemanticFlag;
import org.glavo.oruto.core.semantics.SemanticRole;
import org.glavo.oruto.theme.material3.Material3Tokens;
import org.glavo.oruto.widgets.PresentationDetent;
import org.glavo.oruto.widgets.SheetWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Material Design 3 bottom sheet delegating detent snapping, drag gestures, scrim,
/// dismissal vetoing, and Back handling directly to {@link SheetWidget} and {@link PresentationDetent}.
@NotNullByDefault
public final class M3BottomSheetWidget extends ContainerWidget {
    /// Presentation mode.
    @NotNullByDefault
    public enum Mode {
        /// Overlay sheet with scrim barrier, focus trap, Escape, and Back dismissal.
        MODAL,
        /// Non-blocking sheet whose backdrop passes pointer input through.
        STANDARD
    }

    /// Underlying generic sheet managing gestures, spring physics, scrim, and Back registration.
    private final SheetWidget sheet;
    /// Active presentation mode.
    private final Mode mode;
    /// Last viewport height seen during layout.
    private float lastViewportHeight = 800f;

    /// Constructs an MD3 bottom sheet wrapping {@link SheetWidget}.
    public M3BottomSheetWidget(Mode mode, Widget content,
                               ReadableSignal<@Nullable PresentationDetent> detent,
                               Consumer<@Nullable PresentationDetent> onDetentChange) {
        this.mode = Objects.requireNonNull(mode, "mode");
        this.sheet = SheetWidget.controlled(
                        Objects.requireNonNull(content, "content"),
                        Objects.requireNonNull(detent, "detent"),
                        Objects.requireNonNull(onDetentChange, "onDetentChange"))
                .detents(List.of(PresentationDetent.MEDIUM, PresentationDetent.LARGE))
                .surfaceCornerRadius(28f);
        if (mode == Mode.STANDARD) {
            this.sheet.largestUndimmedDetent(PresentationDetent.LARGE);
        }
        children(sheet);
        hitTestPolicy(HitTestPolicy.PASSTHROUGH);
        semanticName("Bottom sheet");
    }

    /// Creates a modal MD3 bottom sheet controlled by a {@link PresentationDetent} signal (`null` = hidden).
    public static M3BottomSheetWidget modal(Widget content,
                                            ReadableSignal<@Nullable PresentationDetent> detent,
                                            Consumer<@Nullable PresentationDetent> onDetentChange) {
        return new M3BottomSheetWidget(Mode.MODAL, content, detent, onDetentChange);
    }

    /// Creates a standard non-blocking MD3 bottom sheet controlled by a {@link PresentationDetent} signal.
    public static M3BottomSheetWidget standard(Widget content,
                                               ReadableSignal<@Nullable PresentationDetent> detent,
                                               Consumer<@Nullable PresentationDetent> onDetentChange) {
        return new M3BottomSheetWidget(Mode.STANDARD, content, detent, onDetentChange);
    }

    /// Shows or hides the drag handle pill.
    public M3BottomSheetWidget showDragHandle(boolean show) {
        checkMutation();
        sheet.showDragHandle(show);
        return this;
    }

    /// Configures allowed resting {@link PresentationDetent} stops.
    public M3BottomSheetWidget detents(List<PresentationDetent> values) {
        checkMutation();
        sheet.detents(values);
        return this;
    }

    /// Installs a dismissal veto callback forwarded to {@link SheetWidget#onCloseRequest}.
    public M3BottomSheetWidget onCloseRequest(BooleanSupplier allow) {
        checkMutation();
        sheet.onCloseRequest(allow);
        return this;
    }

    /// Returns the underlying {@link SheetWidget}.
    public SheetWidget sheet() {
        return sheet;
    }

    /// Requests transition to {@code target} (`null` dismisses).
    public void requestDetent(@Nullable PresentationDetent target) {
        if (target == null) sheet.close();
        else sheet.open(target);
    }

    /// Attempts to handle a Back navigation press by dismissing the sheet when open.
    public boolean handleBack() {
        return sheet.isOpen() && sheet.close();
    }

    /// Returns the current animated height fraction relative to the last viewport height.
    public float currentFraction() {
        return lastViewportHeight <= 0f ? 0f : sheet.currentHeight() / lastViewportHeight;
    }

    /// Exposes `DIALOG` role when modal and open.
    @Override
    public SemanticRole semanticRole() {
        return mode == Mode.MODAL ? SemanticRole.DIALOG : SemanticRole.REGION;
    }

    /// Marks modal sheets with `MODAL` semantics while visible.
    @Override
    public int semanticFlags(@Nullable PartId part) {
        return mode == Mode.MODAL && sheet.isOpen() ? SemanticFlag.MODAL.mask() : 0;
    }

    /// Elevates open modal sheets above standard content.
    @Override
    public boolean isOverlay() {
        return mode == Mode.MODAL && sheet.isOverlay();
    }

    /// Applies the active MD3 extraLarge surface corner token once mounted outside layout.
    @Override
    protected void onMount() {
        super.onMount();
        float radius = Material3Tokens.from(environment()).shapes().extraLarge();
        sheet.surfaceCornerRadius(radius);
    }

    @Override
    public LayoutMetrics measure(LayoutContext cx, BoxConstraints limits) {
        if (Float.isFinite(limits.maxHeight()) && limits.maxHeight() > 0f) {
            lastViewportHeight = limits.maxHeight();
        }
        var metrics = cx.layout(sheet, limits, false);
        cx.place(sheet, 0f, 0f);
        return metrics;
    }
}
