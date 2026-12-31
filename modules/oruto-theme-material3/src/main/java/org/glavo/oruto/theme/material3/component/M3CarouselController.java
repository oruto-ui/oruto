package org.glavo.oruto.theme.material3.component;

import java.util.Objects;
import org.glavo.oruto.base.reactive.FloatSignal;
import org.glavo.oruto.base.reactive.IntSignal;
import org.glavo.oruto.base.reactive.ReadableFloatSignal;
import org.glavo.oruto.base.reactive.ReadableIntSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.component.ControllerAttachment;
import org.glavo.oruto.core.component.Widget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Formal single-owner imperative controller for {@link M3CarouselWidget}.
@NotNullByDefault
public final class M3CarouselController {
    /// Mounted carousel handle executing programmatic scrolling.
    @NotNullByDefault
    public interface CarouselHandle {
        /// Scrolls to {@code index}, optionally animating with the active MD3 spatial spring.
        void scrollToItem(int index, boolean animated);

        /// Returns the current item count.
        int itemCount();
    }

    /// Active focal item index signal.
    private final IntSignal activeIndex = Signal.ofInt(0);
    /// Current scroll offset signal in logical dp.
    private final FloatSignal scrollOffset = Signal.ofFloat(0f);
    /// Transactional attachment guard matching `ScrollController` / `M3SideSheetController`.
    private final ControllerAttachment<CarouselHandle> attachment =
            new ControllerAttachment<>("M3CarouselController");

    /// Creates a new carousel controller starting at index `0`.
    public M3CarouselController() {}

    /// Attaches a mounted carousel owner and returns its mount generation.
    public MountId attach(Widget owner, CarouselHandle handle) {
        attachment.attach(owner, Objects.requireNonNull(handle, "handle"));
        return owner.mountId();
    }

    /// Detaches only when matching the active owner and mount generation.
    public void detach(Widget owner, MountId mountId) {
        attachment.detach(owner, mountId);
    }

    /// Updates observed active index and scroll offset from the mounted carousel.
    void sync(int index, float offset) {
        if (activeIndex.peek() != index) activeIndex.set(index);
        if (Float.compare(scrollOffset.peek(), offset) != 0) scrollOffset.set(offset);
    }

    /// Reactive focal item index signal.
    public ReadableIntSignal activeIndex() {
        return activeIndex;
    }

    /// Reactive main-axis scroll offset signal in logical dp.
    public ReadableFloatSignal scrollOffset() {
        return scrollOffset;
    }

    /// Scrolls the attached carousel to {@code index}.
    public void scrollToItem(int index, boolean animated) {
        attachment.checkThread();
        @Nullable CarouselHandle handle = attachment.target();
        if (handle != null) {
            handle.scrollToItem(index, animated);
        } else {
            activeIndex.set(Math.max(0, index));
        }
    }

    /// Advances to the next focal item (animated).
    public void next() {
        attachment.checkThread();
        @Nullable CarouselHandle handle = attachment.target();
        int maxIdx = handle == null ? Integer.MAX_VALUE : Math.max(0, handle.itemCount() - 1);
        scrollToItem(Math.min(maxIdx, activeIndex.peek() + 1), true);
    }

    /// Moves to the previous focal item (animated).
    public void previous() {
        attachment.checkThread();
        scrollToItem(Math.max(0, activeIndex.peek() - 1), true);
    }

    /// Reports whether a live carousel widget is currently attached.
    public boolean isAttached() {
        return attachment.isAttached();
    }
}
