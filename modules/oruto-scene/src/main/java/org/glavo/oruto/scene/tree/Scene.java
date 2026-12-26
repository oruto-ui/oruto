package org.glavo.oruto.scene.tree;

import org.glavo.oruto.scene.composition.CompositionTrackTable;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.resource.FontResourceId;
import org.glavo.oruto.base.resource.ImageResourceId;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable logical frame with the complete resource footprint of its tree.
@SuppressWarnings("exports")
@NotNullByDefault
public final class Scene {
    /// Independent animation descriptors.
    private final CompositionTrackTable compositionTracks;
    /// Nonnegative commit version.
    private final long commitVersion;
    /// Viewport dimensions in logical units.
    private final Size viewportSize;
    /// Device pixels per logical unit.
    private final float scaleFactor;
    /// Viewport clear color.
    private final Color backgroundColor;
    /// Root of the immutable tree.
    private final SceneNode root;
    /// Reachable image resources.
    private final @Unmodifiable Set<ImageResourceId> imageDependencies;
    /// Enables dependency propagation only for scenes containing lenses.
    private final boolean hasGlass;
    /// Reachable font faces.
    private final @Unmodifiable Set<FontResourceId> fontDependencies;

    /// Collects dependencies once, including clipped and scrolled content.
    private Scene(long commitVersion, Size viewportSize, float scaleFactor, Color backgroundColor, SceneNode root,
                  CompositionTrackTable compositionTracks) {
        this.compositionTracks = Objects.requireNonNull(compositionTracks);
        if (commitVersion < 0 || !Float.isFinite(scaleFactor) || scaleFactor <= 0) {
            throw new IllegalArgumentException("Invalid commit version or scale factor");
        }
        this.commitVersion = commitVersion;
        this.viewportSize = Objects.requireNonNull(viewportSize);
        this.scaleFactor = scaleFactor;
        this.backgroundColor = Objects.requireNonNull(backgroundColor);
        this.root = Objects.requireNonNull(root);
        var images = new HashSet<ImageResourceId>();
        var fonts = new HashSet<FontResourceId>();
        hasGlass = collect(root, images, fonts);
        imageDependencies = Set.copyOf(images);
        fontDependencies = Set.copyOf(fonts);
    }

    /// Visits references without expanding the command tapes.
    private static boolean collect(SceneNode node, Set<ImageResourceId> images, Set<FontResourceId> fonts) {
        return switch (node) {
            case GroupNode group -> {
                boolean found = false;
                var children = group.children();
                for (int i = 0; i < children.size(); i++) {
                    found |= collect(children.get(i), images, fonts);
                }
                yield found;
            }
            case TransformNode n -> collect(n.child(), images, fonts);
            case ClipNode n -> collect(n.child(), images, fonts);
            case LayerNode n -> {
                boolean childGlass = collect(n.child(), images, fonts);
                yield childGlass || n.spec().backdropBlurRadius() > 0;
            }
            case ScrollNode n -> collect(n.child(), images, fonts);
            case DisplayListNode leaf -> {
                if (!leaf.displayList().imageDependencies().isEmpty()) images.addAll(leaf.displayList().imageDependencies());
                if (!leaf.displayList().fontDependencies().isEmpty()) fonts.addAll(leaf.displayList().fontDependencies());
                yield !leaf.displayList().lensArea().isEmpty() || leaf.displayList().hasUnboundedLens();
            }
        };
    }

    /// Creates a snapshot with a positive finite scale and a nonnegative version.
    public static Scene of(long commitVersion, Size viewportSize, float scaleFactor,
                           Color backgroundColor, SceneNode root) {
        return new Scene(commitVersion, viewportSize, scaleFactor, backgroundColor, root, CompositionTrackTable.EMPTY);
    }

    /// Creates a snapshot with independent animation descriptors.
    public static Scene of(long commitVersion, Size viewportSize, float scaleFactor, Color backgroundColor,
                           SceneNode root, CompositionTrackTable compositionTracks) {
        return new Scene(commitVersion, viewportSize, scaleFactor, backgroundColor, root, compositionTracks);
    }

    /// Independent animation descriptors.
    public CompositionTrackTable compositionTracks() {
        return compositionTracks;
    }

    /// Whether the snapshot has any animation descriptors.
    public boolean hasCompositionTracks() {
        return !compositionTracks.isEmpty();
    }

    /// Nonnegative commit version.
    public long commitVersion() {
        return commitVersion;
    }

    /// Viewport dimensions in logical units.
    public Size viewportSize() {
        return viewportSize;
    }

    /// Device pixels per logical unit.
    public float scaleFactor() {
        return scaleFactor;
    }

    /// Viewport clear color.
    public Color backgroundColor() {
        return backgroundColor;
    }

    /// Root of the immutable tree.
    public SceneNode root() {
        return root;
    }

    /// Whether the recorded tree contains an optical lens or backdrop blur.
    public boolean hasBackdropEffects() {
        return hasGlass;
    }

    /// Reachable image resources.
    public @Unmodifiable Set<ImageResourceId> imageDependencies() {
        return imageDependencies;
    }

    /// Reachable font faces.
    public @Unmodifiable Set<FontResourceId> fontDependencies() {
        return fontDependencies;
    }
}
