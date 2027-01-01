package org.glavo.oruto.theme.fluent2.component;

import java.util.Objects;
import org.glavo.oruto.core.MountId;
import org.glavo.oruto.core.component.ControllerAttachment;
import org.glavo.oruto.core.component.Widget;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Transactional imperative controller for one mounted {@link Fluent2NavigationViewWidget}.
@NotNullByDefault
public final class Fluent2NavigationViewController {
    /// Mounted view operations exposed to this controller.
    @NotNullByDefault
    interface Handle {
        void openPane();
        void closePane();
        void togglePane();
        boolean isPaneOpen();
        void expandGroup(Object key);
        void collapseGroup(Object key);
        boolean isGroupExpanded(Object key);
    }

    /// Single-owner transactional mount attachment.
    private final ControllerAttachment<Handle> attachment =
            new ControllerAttachment<>("Fluent2NavigationViewController");

    /// Creates a detached controller.
    public Fluent2NavigationViewController() {}

    /// Attaches a mounted navigation view and returns its generation token.
    MountId attach(Widget owner, Handle handle) {
        attachment.attach(owner, handle);
        return owner.mountId();
    }

    /// Detaches a matching mount generation cleanly.
    void detach(Widget owner, MountId id) {
        attachment.detach(owner, id);
    }

    /// Opens the navigation pane (or expands the overlay drawer in compact/minimal modes).
    public void openPane() {
        @Nullable Handle h = attachment.target();
        if (h != null) h.openPane();
    }

    /// Closes the navigation pane (or collapses the overlay drawer in compact/minimal modes).
    public void closePane() {
        @Nullable Handle h = attachment.target();
        if (h != null) h.closePane();
    }

    /// Toggles the navigation pane open or collapsed.
    public void togglePane() {
        @Nullable Handle h = attachment.target();
        if (h != null) h.togglePane();
    }

    /// Returns whether the overlay/expanded pane is currently open.
    public boolean isPaneOpen() {
        @Nullable Handle h = attachment.target();
        return h != null && h.isPaneOpen();
    }

    /// Expands a hierarchical navigation group matching {@code key}.
    public void expandGroup(Object key) {
        Objects.requireNonNull(key, "key");
        @Nullable Handle h = attachment.target();
        if (h != null) h.expandGroup(key);
    }

    /// Collapses a hierarchical navigation group matching {@code key}.
    public void collapseGroup(Object key) {
        Objects.requireNonNull(key, "key");
        @Nullable Handle h = attachment.target();
        if (h != null) h.collapseGroup(key);
    }

    /// Returns whether the hierarchical group matching {@code key} is currently expanded.
    public boolean isGroupExpanded(Object key) {
        Objects.requireNonNull(key, "key");
        @Nullable Handle h = attachment.target();
        return h != null && h.isGroupExpanded(key);
    }
}
