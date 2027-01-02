package org.glavo.oruto.scene3d.animation;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.glavo.oruto.scene3d.CameraNode3D;
import org.glavo.oruto.scene3d.Group3D;
import org.glavo.oruto.scene3d.InstancedMeshNode3D;
import org.glavo.oruto.scene3d.LightNode3D;
import org.glavo.oruto.scene3d.MeshNode3D;
import org.glavo.oruto.scene3d.Object3D;
import org.glavo.oruto.scene3d.math.Mat4;
import org.glavo.oruto.scene3d.math.Quat;
import org.glavo.oruto.scene3d.math.Transform3D;
import org.glavo.oruto.scene3d.math.Vec3;
import org.glavo.oruto.scene3d.mesh.Mesh3D;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.UnmodifiableView;

/// Stateful animation playback controller blending active {@link AnimationAction3D} tracks and evaluating
/// immutable {@link Group3D} scene snapshots with optional linear-blend vertex skinning.
@NotNullByDefault
public final class AnimationMixer3D {
    /// Registered actions in creation order.
    private final List<AnimationAction3D> actions = new ArrayList<>();
    /// Lookup mapping each clip instance to its reusable action handle.
    private final Map<AnimationClip3D, AnimationAction3D> actionsByClip = new IdentityHashMap<>();
    /// Optional listener notified when action playback state changes externally or after updates.
    private @Nullable Runnable stateChangeListener;

    /// Creates an empty animation mixer with no active actions.
    public AnimationMixer3D() {}

    /// Registers or replaces an internal listener invoked whenever action playback state changes.
    /// Used by {@code Viewport3DWidget} to reconcile frame-ticker registration immediately.
    public void setStateChangeListener(@Nullable Runnable listener) {
        this.stateChangeListener = listener;
    }

    /// Returns an existing action for {@code clip}, or creates a new stopped handle bound to {@code clip}.
    public AnimationAction3D clipAction(AnimationClip3D clip) {
        Objects.requireNonNull(clip, "clip");
        @Nullable AnimationAction3D existing = actionsByClip.get(clip);
        if (existing != null) {
            return existing;
        }
        var action = new AnimationAction3D(this, clip);
        actions.add(action);
        actionsByClip.put(clip, action);
        return action;
    }

    /// Starts or resumes playback of {@code clip}, restoring weight to {@code 1} when previously zeroed.
    public AnimationAction3D play(AnimationClip3D clip) {
        AnimationAction3D action = clipAction(clip);
        if (action.weight == 0f && !action.isFadingIn()) {
            action.weight = 1f;
        }
        action.clearFade();
        return action.play();
    }

    /// Stops all actions managed by this mixer immediately.
    public void stopAll() {
        boolean anyChanged = false;
        for (int i = 0; i < actions.size(); i++) {
            AnimationAction3D a = actions.get(i);
            if (!a.stopped || !a.paused || a.fading || a.timeSeconds != 0f) {
                a.stopped = true;
                a.paused = true;
                a.finished = false;
                a.timeSeconds = 0f;
                a.pingPongReverse = false;
                a.clearFade();
                anyChanged = true;
            }
        }
        if (anyChanged) {
            notifyStateChanged();
        }
    }

    /// Returns a read-only live view of all actions owned by this mixer.
    public @UnmodifiableView List<AnimationAction3D> actions() {
        return Collections.unmodifiableList(actions);
    }

    /// Returns {@code true} strictly when at least one action is actively playing and requires frame ticks.
    public boolean hasActiveAnimations() {
        for (int i = 0; i < actions.size(); i++) {
            if (actions.get(i).playing()) {
                return true;
            }
        }
        return false;
    }

    /// Advances all playing actions and active cross-fades by {@code deltaSeconds}.
    /// Returns {@code true} if any action state changed.
    public boolean update(float deltaSeconds) {
        if (!Float.isFinite(deltaSeconds)) {
            throw new IllegalArgumentException("deltaSeconds must be finite: " + deltaSeconds);
        }
        if (deltaSeconds <= 0f) {
            return false;
        }
        boolean changed = false;
        for (int i = 0; i < actions.size(); i++) {
            AnimationAction3D a = actions.get(i);
            if (!a.playing()) {
                continue;
            }
            if (a.fading) {
                a.fadeElapsed += deltaSeconds;
                float t = a.fadeDuration > 0f ? Math.clamp(a.fadeElapsed / a.fadeDuration, 0f, 1f) : 1f;
                a.weight = a.fadeStartWeight + (a.fadeTargetWeight - a.fadeStartWeight) * t;
                if (t >= 1f) {
                    boolean stopAfter = a.stopOnFadeComplete;
                    a.clearFade();
                    if (stopAfter) {
                        a.finishFadeOut();
                        changed = true;
                        continue;
                    }
                }
            }
            advanceTime(a, deltaSeconds);
            changed = true;
        }
        return changed;
    }

    /// Advances a single action's local playback timestamp according to its {@link AnimationLoopMode}.
    private static void advanceTime(AnimationAction3D a, float deltaSeconds) {
        float duration = a.clip().durationSeconds();
        float signedDt = deltaSeconds * a.timeScale;
        if (duration <= 0f) {
            a.timeSeconds = 0f;
            if (a.loopMode == AnimationLoopMode.ONCE_CLAMP) {
                a.finished = true;
            }
            return;
        }
        switch (a.loopMode) {
            case ONCE_CLAMP -> {
                float next = a.timeSeconds + signedDt;
                if (signedDt >= 0f && next >= duration) {
                    a.timeSeconds = duration;
                    a.finished = true;
                } else if (signedDt < 0f && next <= 0f) {
                    a.timeSeconds = 0f;
                    a.finished = true;
                } else {
                    a.timeSeconds = Math.clamp(next, 0f, duration);
                }
            }
            case REPEAT -> {
                double wrapped = (a.timeSeconds + (double) signedDt) % duration;
                if (wrapped < 0.0) {
                    wrapped += duration;
                }
                a.timeSeconds = (float) wrapped;
            }
            case PING_PONG -> {
                double period = 2.0 * duration;
                double pos = a.pingPongReverse ? (period - a.timeSeconds) : a.timeSeconds;
                double nextPos = (pos + signedDt) % period;
                if (nextPos < 0.0) {
                    nextPos += period;
                }
                if (nextPos > duration) {
                    a.timeSeconds = (float) (period - nextPos);
                    a.pingPongReverse = true;
                } else {
                    a.timeSeconds = (float) nextPos;
                    a.pingPongReverse = false;
                }
            }
        }
    }

    /// Produces a new immutable {@link Group3D} snapshot with weighted blended TRS overrides and evaluated
    /// {@link SkinnedMesh3D} vertex deformations, without mutating {@code baseScene}.
    public Group3D evaluate(Group3D baseScene) {
        Objects.requireNonNull(baseScene, "baseScene");

        Map<String, PoseAccumulator> accumulators = null;
        float[] tmp = new float[4];

        for (int i = 0; i < actions.size(); i++) {
            AnimationAction3D a = actions.get(i);
            if (a.stopped || a.weight <= 0f) {
                continue;
            }
            float w = a.weight;
            float t = a.timeSeconds;
            List<AnimationChannel3D> channels = a.clip().channels();
            if (channels.isEmpty()) {
                continue;
            }
            if (accumulators == null) {
                accumulators = new HashMap<>();
            }
            for (int c = 0; c < channels.size(); c++) {
                AnimationChannel3D ch = channels.get(c);
                ch.sample(t, tmp);
                PoseAccumulator acc = accumulators.computeIfAbsent(ch.nodeId(), _ -> new PoseAccumulator());
                switch (ch.property()) {
                    case TRANSLATION -> acc.addTranslation(tmp[0], tmp[1], tmp[2], w);
                    case SCALE -> acc.addScale(tmp[0], tmp[1], tmp[2], w);
                    case ROTATION -> acc.addRotation(tmp[0], tmp[1], tmp[2], tmp[3], w);
                }
            }
        }

        boolean hasSkins = containsSkinnedMesh(baseScene);
        if (accumulators == null && !hasSkins) {
            return baseScene;
        }

        Group3D posed = accumulators == null
                ? baseScene
                : (Group3D) applyPose(baseScene, accumulators);

        if (!hasSkins) {
            return posed;
        }

        Map<String, Mat4> worldMatrices = new HashMap<>();
        collectWorldMatrices(posed, Mat4.IDENTITY, worldMatrices);
        return (Group3D) applySkinning(posed, Mat4.IDENTITY, worldMatrices);
    }

    /// Invokes {@link #stateChangeListener} when attached.
    void notifyStateChanged() {
        @Nullable Runnable listener = stateChangeListener;
        if (listener != null) {
            listener.run();
        }
    }

    /// Checks whether any {@link MeshNode3D} in the subtree carries a {@link SkinnedMesh3D}.
    private static boolean containsSkinnedMesh(Object3D node) {
        if (node instanceof MeshNode3D meshNode && meshNode.skin() != null) {
            return true;
        }
        List<Object3D> children = node.children();
        for (int i = 0; i < children.size(); i++) {
            if (containsSkinnedMesh(children.get(i))) {
                return true;
            }
        }
        return false;
    }

    /// Recursively applies blended TRS overrides while preserving structural sharing for untouched subtrees.
    private static Object3D applyPose(Object3D node, Map<String, PoseAccumulator> accumulators) {
        @Nullable PoseAccumulator acc = accumulators.get(node.id());
        Transform3D nextTransform = acc != null ? acc.resolve(node.localTransform()) : node.localTransform();

        List<Object3D> oldChildren = node.children();
        int count = oldChildren.size();
        @Nullable List<Object3D> newChildren = null;
        for (int i = 0; i < count; i++) {
            Object3D oldChild = oldChildren.get(i);
            Object3D newChild = applyPose(oldChild, accumulators);
            if (newChild != oldChild) {
                if (newChildren == null) {
                    newChildren = new ArrayList<>(oldChildren);
                }
                newChildren.set(i, newChild);
            }
        }

        if (nextTransform == node.localTransform() && newChildren == null) {
            return node;
        }
        List<Object3D> finalChildren = newChildren != null ? newChildren : oldChildren;
        return rebuildNode(node, nextTransform, finalChildren);
    }

    /// Rebuilds an immutable {@link Object3D} copy with updated transform and child list.
    private static Object3D rebuildNode(Object3D node, Transform3D transform, List<Object3D> children) {
        return switch (node) {
            case Group3D g -> new Group3D(g.id(), transform, g.visible(), g.pickable(), g.userData(), children);
            case MeshNode3D m -> new MeshNode3D(m.id(), m.mesh(), m.material(), transform,
                    m.visible(), m.pickable(), m.userData(), children, m.skin());
            case InstancedMeshNode3D im -> new InstancedMeshNode3D(im.id(), im.mesh(), im.material(),
                    im.instances(), transform, im.visible(), im.pickable(), im.userData(), children);
            case LightNode3D l -> new LightNode3D(l.id(), l.kind(), l.color(), l.intensity(), l.range(),
                    l.innerConeRadians(), l.outerConeRadians(), l.castShadow(), transform,
                    l.visible(), l.pickable(), l.userData(), children);
            case CameraNode3D c -> new CameraNode3D(c.id(), c.orthographic(), c.fovYRadians(), c.orthoHalfHeight(),
                    c.near(), c.far(), transform, c.visible(), c.pickable(), c.userData(), children);
        };
    }

    /// Populates {@code out} with resolved world-space matrices indexed by {@link Object3D#id()}.
    private static void collectWorldMatrices(Object3D node, Mat4 parentWorld, Map<String, Mat4> out) {
        Mat4 world = parentWorld.multiply(node.localTransform().toMatrix());
        out.put(node.id(), world);
        List<Object3D> children = node.children();
        for (int i = 0; i < children.size(); i++) {
            collectWorldMatrices(children.get(i), world, out);
        }
    }

    /// Recursively deforms all skinned {@link MeshNode3D} instances using the resolved world matrix map.
    private static Object3D applySkinning(Object3D node, Mat4 parentWorld, Map<String, Mat4> worldMatrices) {
        Mat4 world = parentWorld.multiply(node.localTransform().toMatrix());
        List<Object3D> oldChildren = node.children();
        int count = oldChildren.size();
        @Nullable List<Object3D> newChildren = null;
        for (int i = 0; i < count; i++) {
            Object3D oldChild = oldChildren.get(i);
            Object3D newChild = applySkinning(oldChild, world, worldMatrices);
            if (newChild != oldChild) {
                if (newChildren == null) {
                    newChildren = new ArrayList<>(oldChildren);
                }
                newChildren.set(i, newChild);
            }
        }
        List<Object3D> finalChildren = newChildren != null ? newChildren : oldChildren;

        if (node instanceof MeshNode3D m && m.skin() != null) {
            Mesh3D deformed = m.skin().deform(worldMatrices, world);
            return new MeshNode3D(m.id(), deformed, m.material(), m.localTransform(),
                    m.visible(), m.pickable(), m.userData(), finalChildren, m.skin());
        }
        if (newChildren == null) {
            return node;
        }
        return rebuildNode(node, node.localTransform(), finalChildren);
    }

    /// Weighted TRS accumulator blending multiple simultaneous animation channels targeting one node.
    @NotNullByDefault
    private static final class PoseAccumulator {
        /// Weighted translation sum and total weight.
        private float tx, ty, tz, tWeight;
        /// Weighted scale sum and total weight.
        private float sx, sy, sz, sWeight;
        /// Reference quaternion for shortest-path hemisphere alignment.
        private float rxRef, ryRef, rzRef, rwRef;
        /// Weighted quaternion sum and total weight.
        private float rx, ry, rz, rw, rWeight;

        /// Adds a weighted translation sample.
        void addTranslation(float x, float y, float z, float w) {
            tx += x * w;
            ty += y * w;
            tz += z * w;
            tWeight += w;
        }

        /// Adds a weighted scale sample.
        void addScale(float x, float y, float z, float w) {
            sx += x * w;
            sy += y * w;
            sz += z * w;
            sWeight += w;
        }

        /// Adds a weighted shortest-path aligned rotation quaternion sample.
        void addRotation(float x, float y, float z, float qw, float w) {
            if (rWeight == 0f) {
                rxRef = x;
                ryRef = y;
                rzRef = z;
                rwRef = qw;
            } else {
                float dot = rxRef * x + ryRef * y + rzRef * z + rwRef * qw;
                if (dot < 0f) {
                    x = -x;
                    y = -y;
                    z = -z;
                    qw = -qw;
                }
            }
            rx += x * w;
            ry += y * w;
            rz += z * w;
            rw += qw * w;
            rWeight += w;
        }

        /// Resolves the final blended {@link Transform3D}, mixing with {@code base} when total weight is below {@code 1}.
        Transform3D resolve(Transform3D base) {
            Vec3 pos = base.position();
            if (tWeight > 0f) {
                if (tWeight < 1f) {
                    float bw = 1f - tWeight;
                    pos = new Vec3(pos.x() * bw + tx, pos.y() * bw + ty, pos.z() * bw + tz);
                } else {
                    float inv = 1f / tWeight;
                    pos = new Vec3(tx * inv, ty * inv, tz * inv);
                }
            }

            Vec3 scl = base.scale();
            if (sWeight > 0f) {
                if (sWeight < 1f) {
                    float bw = 1f - sWeight;
                    scl = new Vec3(scl.x() * bw + sx, scl.y() * bw + sy, scl.z() * bw + sz);
                } else {
                    float inv = 1f / sWeight;
                    scl = new Vec3(sx * inv, sy * inv, sz * inv);
                }
            }

            Quat rot = base.rotation();
            if (rWeight > 0f) {
                if (rWeight < 1f) {
                    float bw = 1f - rWeight;
                    float bx = rot.x(), by = rot.y(), bz = rot.z(), bqw = rot.w();
                    if (rxRef * bx + ryRef * by + rzRef * bz + rwRef * bqw < 0f) {
                        bx = -bx;
                        by = -by;
                        bz = -bz;
                        bqw = -bqw;
                    }
                    rot = new Quat(bx * bw + rx, by * bw + ry, bz * bw + rz, bqw * bw + rw).normalized();
                } else {
                    rot = new Quat(rx, ry, rz, rw).normalized();
                }
            }
            return new Transform3D(pos, rot, scl);
        }
    }
}
