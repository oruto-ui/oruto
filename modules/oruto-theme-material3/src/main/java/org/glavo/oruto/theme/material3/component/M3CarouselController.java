package org.glavo.oruto.theme.material3.component;

import java.util.Objects;
import org.glavo.oruto.base.reactive.ReadableFloatSignal;
import org.glavo.oruto.base.reactive.ReadableIntSignal;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.widgets.CarouselController;
import org.jetbrains.annotations.NotNullByDefault;

/// Formal single-owner imperative controller for {@link M3Carousel}, delegating directly to
/// {@link CarouselController} so state and attachment semantics are shared with zero signal copying.
/// @deprecated Use {@link CarouselController} directly.
@Deprecated(forRemoval = true)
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

    /// Underlying theme-neutral controller.
    private final CarouselController delegate = new CarouselController();

    /// Creates a new carousel controller starting at index `0`.
    public M3CarouselController() {}

    /// Returns the underlying theme-neutral {@link CarouselController} shared with {@link M3Carousel}.
    public CarouselController asCarouselController() {
        return delegate;
    }

    /// Attaches a mounted carousel owner and returns its mount generation.
    public MountId attach(Widget owner, CarouselHandle handle) {
        Objects.requireNonNull(handle, "handle");
        return delegate.attach(owner, new CarouselController.CarouselHandle() {
            @Override public void scrollToItem(int index, boolean animated) {
                handle.scrollToItem(index, animated);
            }
            @Override public int itemCount() {
                return handle.itemCount();
            }
        });
    }

    /// Detaches only when matching the active owner and mount generation.
    public void detach(Widget owner, MountId mountId) {
        delegate.detach(owner, mountId);
    }

    /// Reactive focal item index signal.
    public ReadableIntSignal activeIndex() {
        return delegate.activeIndex();
    }

    /// Reactive main-axis scroll offset signal in logical dp.
    public ReadableFloatSignal scrollOffset() {
        return delegate.scrollOffset();
    }

    /// Scrolls the attached carousel to {@code index}.
    public void scrollToItem(int index, boolean animated) {
        delegate.scrollToItem(index, animated);
    }

    /// Advances to the next focal item (animated).
    public void next() {
        delegate.next();
    }

    /// Moves to the previous focal item (animated).
    public void previous() {
        delegate.previous();
    }

    /// Reports whether a live carousel widget is currently attached.
    public boolean isAttached() {
        return delegate.isAttached();
    }
}
