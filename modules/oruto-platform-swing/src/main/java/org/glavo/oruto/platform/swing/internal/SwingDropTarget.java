package org.glavo.oruto.platform.swing.internal;

import org.glavo.oruto.spi.clipboard.DataTransfer;
import org.glavo.oruto.spi.surface.*;
import java.awt.Component;
import java.awt.Point;
import java.awt.datatransfer.DataFlavor;
import java.awt.dnd.*;
import org.jetbrains.annotations.NotNullByDefault;

/// Negotiates file or text transfers using the effect accepted by the Oruto drop handler.
@NotNullByDefault
final class SwingDropTarget extends DropTargetAdapter {
    /// Application receiver for this installation.
    private final DropTargetHandler handler;
    /// Most recent drag location.
    private Point point = new Point();
    /// Capture transfer formats once per drag instead of querying the source on every motion.
    private DataTransfer preview = DataTransfer.empty();
    /// Last accepted action.
    private int accepted;

    /// Registers native drop listeners on a display-backed component.
    SwingDropTarget(Component component, DropTargetHandler handler) {
        this.handler = handler;
        new DropTarget(component, DnDConstants.ACTION_COPY_OR_MOVE | DnDConstants.ACTION_LINK, this);
    }

    /// Maps the negotiated effect into an AWT action.
    private int deliver(DropAction phase, DataTransfer data) {
        return switch (handler.onDropEvent(new HostDropEvent(phase, point.x, point.y, data, 0))) {
            case NONE -> DnDConstants.ACTION_NONE;
            case MOVE -> DnDConstants.ACTION_MOVE;
            case COPY -> DnDConstants.ACTION_COPY;
            case LINK -> DnDConstants.ACTION_LINK;
        };
    }

    /// Re-evaluates the target as the pointer moves or the source changes action.
    private void drag(DropTargetDragEvent event, DropAction phase) {
        point = event.getLocation();
        if (phase == DropAction.ENTER) preview = SwingClipboard.read(event.getTransferable());
        accepted = deliver(phase, preview) & event.getSourceActions();
        if (accepted == 0) event.rejectDrag();
        else event.acceptDrag(accepted);
    }

    /// Begins a native drag.
    @Override public void dragEnter(DropTargetDragEvent event) { drag(event, DropAction.ENTER); }
    /// Updates a native drag.
    @Override public void dragOver(DropTargetDragEvent event) { drag(event, DropAction.OVER); }
    /// Refreshes the selected operation.
    @Override public void dropActionChanged(DropTargetDragEvent event) { dragOver(event); }
    /// Clears the last target.
    @Override public void dragExit(DropTargetEvent event) {
        accepted = 0;
        preview = DataTransfer.empty();
        deliver(DropAction.LEAVE, DataTransfer.empty());
    }

    /// Reads the payload only after accepting a supported operation.
    @Override public void drop(DropTargetDropEvent event) {
        preview = DataTransfer.empty();
        if ((accepted & event.getSourceActions()) == 0 || !event.isDataFlavorSupported(DataFlavor.stringFlavor)
                && !event.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
            accepted = 0;
            event.rejectDrop();
            return;
        }
        event.acceptDrop(accepted);
        boolean success = false;
        try {
            point = event.getLocation();
            success = deliver(DropAction.DROP, SwingClipboard.read(event.getTransferable())) == accepted;
        } finally {
            accepted = 0;
            event.dropComplete(success);
        }
    }
}
