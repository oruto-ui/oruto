package org.glavo.oruto.core.host;

import org.glavo.oruto.core.CommitSnapshot;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.spi.surface.HostKeyEvent;
import org.glavo.oruto.spi.surface.PopupSurface;
import java.util.List;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// An anchored child with its own widget tree, frame queue and resource pins.
@NotNullByDefault
public final class PopupSession implements AutoCloseable {
    /// Owning window or parent popup session that opened this popup.
    private final WindowHostSession parent;
    /// Owner of the popup UI and renderer.
    private final WindowHostSession session;
    /// Surface for repositioning.
    private final PopupSurface surface;
    /// Live popups retained by the owner.
    private final List<PopupSession> siblings;

    /// Created through the owner window's popup factory.
    PopupSession(WindowHostSession parent, WindowHostSession session, PopupSurface surface, List<PopupSession> siblings) {
        this.parent = parent;
        this.session = session;
        this.surface = surface;
        this.siblings = siblings;
    }

    /// Returns the repositionable platform target.
    public PopupSurface surface() {
        return surface;
    }

    /// Returns this popup's UI writer.
    public UIRuntime runtime() {
        return session.runtime();
    }

    /// Submits any pending popup change.
    public @Nullable CommitSnapshot commit() {
        return session.commit();
    }

    /// Dismisses the innermost open popup first.
    void dismissTopmost() {
        if (!session.dismissPopup()) close();
    }

    /// Forwards keyboard input captured by the activated owner window to this popup.
    void deliverKeyEvent(HostKeyEvent event) {
        session.onKeyEvent(event);
    }

    /// Restores parent IME binding once the last owned popup finishes closing.
    void resumeParentIME() {
        parent.resumeIMEIfIdle();
    }

    /// Releases popup resources without affecting the owner window.
    @Override
    public void close() {
        session.close();
    }

    /// Unlinks the popup once the UI writer can safely perform the teardown.
    void detach() {
        siblings.remove(this);
    }

    /// Only the newest open sibling receives controller navigation.
    boolean frontmost() { return !siblings.isEmpty() && siblings.getLast() == this; }

    /// Borrows the owner's interactive controller stream.
    void remoteControllers(@Nullable org.glavo.oruto.spi.controller.ControllerCapability capability) {
        session.borrowControllers(capability);
    }
}
