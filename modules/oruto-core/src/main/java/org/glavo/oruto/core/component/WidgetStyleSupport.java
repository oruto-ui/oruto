package org.glavo.oruto.core.component;

import java.util.List;
import java.util.Map;
import org.glavo.oruto.core.control.PartId;
import org.glavo.oruto.core.style.StyleInspection;
import org.glavo.oruto.core.style.StyleKey;
import org.glavo.oruto.core.style.StylePropertyTrace;
import org.glavo.oruto.core.style.StyleResolver;
import org.glavo.oruto.core.style.StyleSheet;
import org.glavo.oruto.scene.composition.CompositionSlot;
import org.glavo.oruto.scene.composition.ScalarMotion;
import org.glavo.oruto.spi.surface.CursorShape;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Sparse style storage, part-style lookups, cursor resolution, and style-slot helpers for {@link Widget}.
@NotNullByDefault
final class WidgetStyleSupport {
    /// Sheet installed by the application.
    static final PropertyKey<StyleSheet> SHEET = new PropertyKey<>();
    /// Style state exists only while needed.
    static final PropertyKey<StyleResolver> RESOLVER = new PropertyKey<>();
    /// Transform channel shared by all five style components for the current mount.
    static final PropertyKey<CompositionSlot> STYLE_TRANSFORM = new PropertyKey<>();
    /// Independent opacity channel for the current mount.
    static final PropertyKey<CompositionSlot> STYLE_OPACITY = new PropertyKey<>();

    /// Utility class.
    private WidgetStyleSupport() {}

    /// Allocates a presentation identity only when a transition first needs it.
    static long styleSlot(Widget widget, PropertyKey<CompositionSlot> key) {
        @Nullable var slot = widget.property(key);
        if (slot == null) {
            widget.mountScope().onDispose(() -> widget.store(key, null));
            slot = CompositionSlot.allocate();
            widget.store(key, slot);
        }
        return slot.id();
    }

    /// Resolves widget-level pointer feedback without overriding application declarations.
    static CursorShape cursorShape(Widget widget, boolean disabled, boolean captured) {
        var shape = widget.presented(StyleKey.CURSOR);
        @Nullable var style = widget.property(RESOLVER);
        if (style != null && style.overridesDefault(StyleKey.CURSOR)) return shape;
        if (disabled) return CursorShape.NOT_ALLOWED;
        shape = widget.pointerCursor(shape);
        return captured && shape == CursorShape.GRAB ? CursorShape.GRABBING : shape;
    }

    /// Returns cached style declarations without evaluating bindings or creating a resolver.
    static @Unmodifiable List<StyleInspection> inspectStyles(Widget widget) {
        @Nullable var style = widget.property(RESOLVER);
        return style == null ? List.of() : style.inspect();
    }

    /// Returns cached part style declarations without creating resolvers or evaluating bindings.
    static @Unmodifiable Map<PartId, @Unmodifiable List<StyleInspection>> inspectPartStyles(Widget widget) {
        @Nullable var style = widget.property(RESOLVER);
        return style == null ? Map.of() : style.inspectParts();
    }

    /// Computes an on-demand style cascade without creating or storing a resolver on {@code widget}.
    static @Unmodifiable List<StylePropertyTrace> inspectStyleCascade(Widget widget) {
        @Nullable var style = widget.property(RESOLVER);
        if (style != null) return style.inspectCascade();
        @Nullable StyleResolver parentResolver = null;
        for (@Nullable Widget p = widget.parent(); p != null; p = p.parent()) {
            @Nullable var candidate = p.property(RESOLVER);
            if (candidate != null) {
                parentResolver = candidate;
                break;
            }
        }
        return StyleResolver.inspectCascade(
                widget.environment(),
                widget.pseudoStateMask(),
                widget.defaultStyle(),
                widget.localStyle(),
                parentResolver);
    }

    /// Computes on-demand part style cascades without creating or storing resolvers.
    static @Unmodifiable Map<PartId, @Unmodifiable List<StylePropertyTrace>> inspectPartStyleCascades(Widget widget) {
        @Nullable var style = widget.property(RESOLVER);
        return style == null ? Map.of() : style.inspectPartCascades();
    }

    /// Returns an independently sampled style transition while its descriptor is retained.
    static @Nullable ScalarMotion offloadedMotion(Widget widget, StyleKey<Float> key) {
        @Nullable var style = widget.property(RESOLVER);
        return style == null ? null : style.offloadedMotion(key);
    }
}
