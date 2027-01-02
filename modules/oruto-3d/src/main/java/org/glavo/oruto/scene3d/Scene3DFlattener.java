package org.glavo.oruto.scene3d;

import org.glavo.oruto.scene3d.math.AABB;
import org.glavo.oruto.scene3d.math.Mat4;
import org.glavo.oruto.scene3d.mesh.Mesh3D;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Reusable iterative flattener resolving both flat {@link Scene3D#nodes()} and hierarchical {@link Scene3D#root()}
/// into a pool of {@link FlattenedDraw} items with inherited world transforms, visibility, pickability, and optional
/// frustum culling.
///
/// Steady-state calls perform zero heap allocations once the internal pool and traversal stack have warmed up.
/// Use separate instances per thread.
@NotNullByDefault
public final class Scene3DFlattener {
    /// Pooled flattened draw entry overwritten on each {@link #flatten} call.
    @NotNullByDefault
    public static final class FlattenedDraw {
        /// Node identifier.
        private String id = "";
        /// Geometry mesh.
        private @Nullable Mesh3D mesh;
        /// Surface material.
        private @Nullable Material3D material;
        /// Resolved world-space transform matrix.
        private Mat4 worldTransform = Mat4.IDENTITY;
        /// Local-space bounding box used for frustum culling (aggregate bounds for instanced draws).
        private AABB localBounds = AABB.EMPTY;
        /// Optional instance buffer for {@link InstancedMeshNode3D} draws.
        private @Nullable InstanceBuffer3D instances;
        /// Resolved inherited pickability flag.
        private boolean pickable;
        /// Optional application payload.
        private @Nullable Object userData;
        /// Source legacy node when flattened from {@link Scene3D#nodes()}.
        private @Nullable Node3D legacyNode;

        /// Default pooled constructor.
        private FlattenedDraw() {}

        /// Populates all fields for this flattened draw.
        void set(String id, Mesh3D mesh, Material3D material, Mat4 worldTransform, AABB localBounds,
                 @Nullable InstanceBuffer3D instances, boolean pickable, @Nullable Object userData,
                 @Nullable Node3D legacyNode) {
            this.id = id;
            this.mesh = mesh;
            this.material = material;
            this.worldTransform = worldTransform;
            this.localBounds = localBounds;
            this.instances = instances;
            this.pickable = pickable;
            this.userData = userData;
            this.legacyNode = legacyNode;
        }

        /// Releases retained object references when clearing the pool.
        void reset() {
            this.id = "";
            this.mesh = null;
            this.material = null;
            this.worldTransform = Mat4.IDENTITY;
            this.localBounds = AABB.EMPTY;
            this.instances = null;
            this.pickable = false;
            this.userData = null;
            this.legacyNode = null;
        }

        /// Logical identifier of the source node.
        public String id() { return id; }

        /// Mesh geometry for this draw.
        public Mesh3D mesh() { return Objects.requireNonNull(mesh); }

        /// Material for this draw.
        public Material3D material() { return Objects.requireNonNull(material); }

        /// Resolved world-space transform matrix.
        public Mat4 worldTransform() { return worldTransform; }

        /// Local-space bounds (aggregate local bounds for instanced draws).
        public AABB localBounds() { return localBounds; }

        /// Per-instance data when originating from an {@link InstancedMeshNode3D}, or {@code null}.
        public @Nullable InstanceBuffer3D instances() { return instances; }

        /// Inherited pickability flag.
        public boolean pickable() { return pickable; }

        /// Optional application-defined payload.
        public @Nullable Object userData() { return userData; }

        /// Original {@link Node3D} when originating from {@link Scene3D#nodes()}, or {@code null}.
        public @Nullable Node3D legacyNode() { return legacyNode; }

        /// Returns a {@link Node3D} view representing this draw (reusing {@link #legacyNode()} when present).
        public Node3D toNode3D() {
            Node3D legacy = legacyNode;
            if (legacy != null) return legacy;
            return new Node3D(id, mesh(), material(), worldTransform, true, pickable, userData);
        }
    }

    /// Reusable pool of flattened draw objects.
    private FlattenedDraw[] pool = new FlattenedDraw[32];
    /// Active draw count in {@link #pool}.
    private int count;

    /// Parallel iterative traversal stack of pending nodes.
    private @Nullable Object3D[] nodeStack = new Object3D[32];
    /// Parallel stack of inherited parent world matrices.
    private Mat4[] worldStack = new Mat4[32];
    /// Parallel stack of inherited parent pickability flags.
    private boolean[] pickStack = new boolean[32];

    /// Creates a flattener with default initial capacity.
    public Scene3DFlattener() {
        for (int i = 0; i < pool.length; i++) {
            pool[i] = new FlattenedDraw();
        }
    }

    /// Flattens all visible renderable entries from {@code scene.nodes()} and {@code scene.root()} into the pool.
    ///
    /// When {@code viewProjection} is non-null, entries whose local bounding boxes fall completely outside the
    /// canonical clip volume are culled. Returns the resulting {@link #drawCount()}.
    public int flatten(Scene3D scene, @Nullable Mat4 viewProjection) {
        Objects.requireNonNull(scene);
        count = 0;

        List<Node3D> nodes = scene.nodes();
        for (int i = 0; i < nodes.size(); i++) {
            Node3D node = nodes.get(i);
            if (!node.visible() || node.mesh().indexCount() == 0) continue;
            AABB localBounds = node.mesh().bounds();
            if (viewProjection != null && SoftwareDrawList.isOutsideFrustum(viewProjection, node.transform(), localBounds)) {
                continue;
            }
            nextSlot().set(node.id(), node.mesh(), node.material(), node.transform(), localBounds,
                    null, node.pickable(), node.userData(), node);
        }

        @Nullable Group3D root = scene.root();
        if (root != null && root.visible()) {
            int sp = 0;
            ensureStackCapacity(1);
            nodeStack[sp] = root;
            worldStack[sp] = Mat4.IDENTITY;
            pickStack[sp] = true;
            sp++;

            while (sp > 0) {
                sp--;
                Object3D current = Objects.requireNonNull(nodeStack[sp]);
                Mat4 parentWorld = worldStack[sp];
                boolean parentPick = pickStack[sp];
                nodeStack[sp] = null;

                if (!current.visible()) continue;
                Mat4 world = parentWorld.multiply(current.localTransform().toMatrix());
                boolean pick = parentPick && current.pickable();

                if (current instanceof MeshNode3D meshNode) {
                    Mesh3D mesh = meshNode.mesh();
                    if (mesh.indexCount() > 0) {
                        AABB localBounds = mesh.bounds();
                        if (viewProjection == null || !SoftwareDrawList.isOutsideFrustum(viewProjection, world, localBounds)) {
                            nextSlot().set(meshNode.id(), mesh, meshNode.material(), world, localBounds,
                                    null, pick, meshNode.userData(), null);
                        }
                    }
                } else if (current instanceof InstancedMeshNode3D instNode) {
                    Mesh3D mesh = instNode.mesh();
                    InstanceBuffer3D instances = instNode.instances();
                    if (mesh.indexCount() > 0 && instances.instanceCount() > 0) {
                        AABB localBounds = instNode.localBounds();
                        if (viewProjection == null || !SoftwareDrawList.isOutsideFrustum(viewProjection, world, localBounds)) {
                            nextSlot().set(instNode.id(), mesh, instNode.material(), world, localBounds,
                                    instances, pick, instNode.userData(), null);
                        }
                    }
                }

                List<Object3D> children = current.children();
                int childCount = children.size();
                if (childCount > 0) {
                    ensureStackCapacity(sp + childCount);
                    // Push children in reverse order so left-to-right declaration order is preserved.
                    for (int i = childCount - 1; i >= 0; i--) {
                        Object3D child = children.get(i);
                        if (!child.visible()) continue;
                        nodeStack[sp] = child;
                        worldStack[sp] = world;
                        pickStack[sp] = pick;
                        sp++;
                    }
                }
            }
        }
        return count;
    }

    /// Number of valid draws produced by the most recent {@link #flatten} call.
    public int drawCount() {
        return count;
    }

    /// Returns the pooled draw at {@code index} ({@code 0 <= index < drawCount()}).
    public FlattenedDraw drawAt(int index) {
        Objects.checkIndex(index, count);
        return pool[index];
    }

    /// Clears references held by pooled entries while retaining allocated pool and stack capacity.
    public void clear() {
        for (int i = 0; i < count; i++) {
            pool[i].reset();
        }
        count = 0;
    }

    /// Acquires the next reusable pool slot, expanding the pool if needed.
    private FlattenedDraw nextSlot() {
        if (count == pool.length) {
            int oldLen = pool.length;
            pool = Arrays.copyOf(pool, oldLen * 2);
            for (int i = oldLen; i < pool.length; i++) {
                pool[i] = new FlattenedDraw();
            }
        }
        return pool[count++];
    }

    /// Ensures the parallel traversal stacks can hold at least {@code required} entries.
    private void ensureStackCapacity(int required) {
        if (required <= nodeStack.length) return;
        int nextLen = Math.max(nodeStack.length * 2, required);
        nodeStack = Arrays.copyOf(nodeStack, nextLen);
        worldStack = Arrays.copyOf(worldStack, nextLen);
        pickStack = Arrays.copyOf(pickStack, nextLen);
    }
}
