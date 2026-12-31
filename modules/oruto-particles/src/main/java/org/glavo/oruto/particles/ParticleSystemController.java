package org.glavo.oruto.particles;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.base.reactive.IntSignal;
import org.glavo.oruto.base.reactive.ReadableIntSignal;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.ControllerAttachment;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Single-writer SoA particle simulation controller supporting transactional widget attachment.
///
/// Stores live particles in flat primitive arrays with O(1) swap-remove compaction and reusable
/// flyweight scopes to avoid per-particle heap allocation during simulation steps.
@NotNullByDefault
public final class ParticleSystemController {
    /// Default particle slot capacity when no explicit limit is supplied.
    public static final int DEFAULT_MAX_PARTICLES = 2048;
    /// Hard upper bound protecting memory allocation from runaway capacities.
    public static final int HARD_MAX_PARTICLES = 65_536;
    /// Default maximum frame delta in seconds (20 FPS floor).
    public static final float DEFAULT_MAX_DELTA_SECONDS = 0.05f;
    /// Default particle lifetime in seconds when a spawner does not override it.
    private static final float DEFAULT_LIFETIME_SECONDS = 1.0f;
    /// Default square particle size in logical pixels when a spawner does not override it.
    private static final float DEFAULT_SIZE = 6.0f;
    /// Default opaque white packed in TriangleMesh ABGR byte order.
    private static final int DEFAULT_COLOR_ABGR = 0xFFFF_FFFF;

    /// Reusable scratch arrays backing single-batch {@code TriangleMesh} packing without per-frame churn.
    @NotNullByDefault
    static final class RenderScratch {
        /// Interleaved vertex positions {@code [x0, y0, ...]}.
        float[] positions = new float[0];
        /// Interleaved vertex UV coordinates {@code [u0, v0, ...]}.
        float[] uvs = new float[0];
        /// Per-vertex packed straight sRGB colors (red in low byte).
        int[] colors = new int[0];
        /// Triangle corner indices.
        int[] indices = new int[0];

        /// Ensures capacity for at least {@code vertices} vertices and {@code indexCount} indices.
        void ensureCapacity(int vertices, int indexCount, boolean needsUVs) {
            int posLen = vertices * 2;
            if (positions.length < posLen) {
                positions = new float[grow(positions.length, posLen)];
            }
            if (needsUVs && uvs.length < posLen) {
                uvs = new float[grow(uvs.length, posLen)];
            }
            if (colors.length < vertices) {
                colors = new int[grow(colors.length, vertices)];
            }
            if (indices.length < indexCount) {
                indices = new int[grow(indices.length, indexCount)];
            }
        }

        /// Computes a power-of-two-style growth target covering {@code needed}.
        private static int grow(int current, int needed) {
            int next = Math.max(64, current);
            while (next < needed) {
                next = next > (Integer.MAX_VALUE / 2) ? needed : next * 2;
            }
            return next;
        }
    }

    /// Maximum number of simultaneously live particles.
    private final int capacity;
    /// Deterministic PRNG used for spawn region sampling and spawn callbacks.
    private final ParticleRandom rng = new ParticleRandom(0x51A7_C1E5_9001L);
    /// Transactional attachment ensuring at most one live {@link ParticleLayerWidget} owns this controller.
    private final ControllerAttachment<ParticleLayerWidget> attachment =
            new ControllerAttachment<>("ParticleSystemController");
    /// Reusable spawn callback flyweight.
    private final ParticleSpawnScope spawnScope;
    /// Reusable update callback flyweight.
    private final ParticleUpdateScope updateScope;
    /// Scratch buffer for sampling {@link SpawnRegion} without allocation.
    private final float[] sampleXY = new float[2];
    /// Reusable vertex packing buffers owned by this single-writer controller.
    final RenderScratch scratch = new RenderScratch();

    /// Flat SoA position X coordinates in widget-local pixels.
    final float[] x;
    /// Flat SoA position Y coordinates in widget-local pixels.
    final float[] y;
    /// Flat SoA horizontal velocities in pixels per second.
    final float[] vx;
    /// Flat SoA vertical velocities in pixels per second.
    final float[] vy;
    /// Flat SoA horizontal accelerations in pixels per second squared.
    final float[] ax;
    /// Flat SoA vertical accelerations in pixels per second squared.
    final float[] ay;
    /// Flat SoA per-particle exponential velocity damping.
    final float[] drag;
    /// Flat SoA rotation angles in radians.
    final float[] rotation;
    /// Flat SoA angular velocities in radians per second.
    final float[] angularVelocity;
    /// Flat SoA unscaled widths in logical pixels.
    final float[] width;
    /// Flat SoA unscaled heights in logical pixels.
    final float[] height;
    /// Flat SoA starting scale multipliers.
    final float[] startScale;
    /// Flat SoA ending scale multipliers.
    final float[] endScale;
    /// Flat SoA elapsed particle ages in seconds.
    final float[] age;
    /// Flat SoA total particle lifetimes in seconds.
    final float[] lifetime;
    /// Flat SoA normalized fade-in fractions.
    final float[] fadeIn;
    /// Flat SoA normalized fade-out fractions.
    final float[] fadeOut;
    /// Flat SoA starting straight sRGB colors (red in low byte).
    final int[] startColorRgba;
    /// Flat SoA ending straight sRGB colors (red in low byte).
    final int[] endColorRgba;
    /// Flat SoA sprite indices for {@link ParticleAtlas.SpriteSheet}.
    final int[] spriteIndex;

    /// Registered physics forces evaluated in insertion order.
    private final List<ParticleForce> forces = new ArrayList<>();
    /// Registered continuous or finite-duration emitters.
    private final List<ParticleEmitter> emitters = new ArrayList<>();
    /// Shared listener installed on emitters to wake the attached widget when enabled state changes.
    private final Runnable emitterListener = () -> notifyHost(false);
    /// Reactive count updated only when {@link #activeCount} changes.
    private final IntSignal activeCountSignal = Signal.ofInt(0);

    /// Optional custom per-particle update callback.
    private @Nullable Consumer<ParticleUpdateScope> updater;
    /// Maximum clamped frame delta in seconds.
    private float maxDeltaSeconds = DEFAULT_MAX_DELTA_SECONDS;
    /// Accumulated simulation time in seconds used by time-varying turbulence.
    private float simulationTime;
    /// Last known viewport width used when bursting outside {@link #step}.
    private float lastViewportWidth;
    /// Last known viewport height used when bursting outside {@link #step}.
    private float lastViewportHeight;
    /// Number of currently live particles in {@code [0, capacity]}.
    private int activeCount;
    /// Whether simulation advancement is paused.
    private boolean paused;
    /// Tight local axis-aligned bounds covering all live particles.
    private Rect activeBounds = Rect.EMPTY;

    /// Creates a controller with {@link #DEFAULT_MAX_PARTICLES} slots.
    public ParticleSystemController() {
        this(DEFAULT_MAX_PARTICLES);
    }

    /// Creates a controller clamping {@code maxParticles} to {@code [1, 65_536]}.
    public ParticleSystemController(int maxParticles) {
        this.capacity = Math.clamp(maxParticles, 1, HARD_MAX_PARTICLES);
        this.x = new float[capacity];
        this.y = new float[capacity];
        this.vx = new float[capacity];
        this.vy = new float[capacity];
        this.ax = new float[capacity];
        this.ay = new float[capacity];
        this.drag = new float[capacity];
        this.rotation = new float[capacity];
        this.angularVelocity = new float[capacity];
        this.width = new float[capacity];
        this.height = new float[capacity];
        this.startScale = new float[capacity];
        this.endScale = new float[capacity];
        this.age = new float[capacity];
        this.lifetime = new float[capacity];
        this.fadeIn = new float[capacity];
        this.fadeOut = new float[capacity];
        this.startColorRgba = new int[capacity];
        this.endColorRgba = new int[capacity];
        this.spriteIndex = new int[capacity];
        this.spawnScope = new ParticleSpawnScope(this, rng);
        this.updateScope = new ParticleUpdateScope(this);
    }

    /// Sets the deterministic PRNG seed used for subsequent spawns.
    public ParticleSystemController seed(long seed) {
        attachment.checkThread();
        rng.setSeed(seed);
        return this;
    }

    /// Sets the maximum frame delta clamp in seconds.
    public ParticleSystemController maxDeltaSeconds(float seconds) {
        attachment.checkThread();
        if (!Float.isFinite(seconds) || seconds <= 0f) {
            throw new IllegalArgumentException("maxDeltaSeconds must be finite and > 0: " + seconds);
        }
        this.maxDeltaSeconds = seconds;
        return this;
    }

    /// Returns the configured slot capacity.
    public int maxParticles() {
        return capacity;
    }

    /// Returns the configured delta clamp in seconds.
    public float maxDeltaSeconds() {
        return maxDeltaSeconds;
    }

    /// Appends a physics force to the simulation.
    public ParticleSystemController addForce(ParticleForce force) {
        attachment.checkThread();
        forces.add(Objects.requireNonNull(force, "force"));
        return this;
    }

    /// Removes all registered physics forces.
    public ParticleSystemController clearForces() {
        attachment.checkThread();
        forces.clear();
        return this;
    }

    /// Installs or clears an optional per-particle update callback.
    public ParticleSystemController setUpdater(@Nullable Consumer<ParticleUpdateScope> updater) {
        attachment.checkThread();
        this.updater = updater;
        return this;
    }

    /// Registers an emitter and wakes the attached layer if active.
    public ParticleSystemController addEmitter(ParticleEmitter emitter) {
        attachment.checkThread();
        Objects.requireNonNull(emitter, "emitter");
        if (!emitters.contains(emitter)) {
            emitter.setStateListener(emitterListener);
            emitters.add(emitter);
            notifyHost(false);
        }
        return this;
    }

    /// Unregisters {@code emitter} from this controller.
    public ParticleSystemController removeEmitter(ParticleEmitter emitter) {
        attachment.checkThread();
        if (emitters.remove(emitter)) {
            emitter.setStateListener(null);
            notifyHost(false);
        }
        return this;
    }

    /// Removes all registered emitters.
    public ParticleSystemController clearEmitters() {
        attachment.checkThread();
        for (int i = 0; i < emitters.size(); i++) {
            emitters.get(i).setStateListener(null);
        }
        emitters.clear();
        notifyHost(false);
        return this;
    }

    /// Spawns up to {@code count} particles at {@code (x, y)}.
    public void burst(int count, float x, float y, Consumer<ParticleSpawnScope> spawner) {
        attachment.checkThread();
        Objects.requireNonNull(spawner, "spawner");
        if (count <= 0 || isSuppressedByHost()) {
            return;
        }
        int spawned = 0;
        for (int i = 0; i < count && activeCount < capacity; i++) {
            spawnSlot(x, y, spawner);
            spawned++;
        }
        if (spawned > 0) {
            recomputeBounds();
            syncActiveCountSignal();
            notifyHost(true);
        }
    }

    /// Spawns up to {@code count} particles sampled from {@code region}.
    public void burst(int count, SpawnRegion region, Consumer<ParticleSpawnScope> spawner) {
        attachment.checkThread();
        Objects.requireNonNull(region, "region");
        Objects.requireNonNull(spawner, "spawner");
        if (count <= 0 || isSuppressedByHost()) {
            return;
        }
        float vw = viewportWidth();
        float vh = viewportHeight();
        int spawned = 0;
        for (int i = 0; i < count && activeCount < capacity; i++) {
            region.sample(vw, vh, rng, sampleXY);
            spawnSlot(sampleXY[0], sampleXY[1], spawner);
            spawned++;
        }
        if (spawned > 0) {
            recomputeBounds();
            syncActiveCountSignal();
            notifyHost(true);
        }
    }

    /// Immediately removes all live particles and triggers repaint if any were cleared.
    public void clear() {
        attachment.checkThread();
        boolean hadParticles = activeCount > 0;
        Rect previous = activeBounds;
        activeCount = 0;
        activeBounds = Rect.EMPTY;
        syncActiveCountSignal();
        if (hadParticles) {
            @Nullable ParticleLayerWidget host = attachment.target();
            if (host != null) {
                host.onControllerCleared(previous);
            }
        }
    }

    /// Pauses simulation advancement and deactivates the attached frame ticker.
    public void pause() {
        attachment.checkThread();
        if (!paused) {
            paused = true;
            notifyHost(false);
        }
    }

    /// Resumes simulation advancement and wakes the attached frame ticker if work remains.
    public void resume() {
        attachment.checkThread();
        if (paused) {
            paused = false;
            notifyHost(false);
        }
    }

    /// Whether simulation advancement is currently paused.
    public boolean isPaused() {
        return paused;
    }

    /// Number of currently live particles.
    public int activeCount() {
        return activeCount;
    }

    /// Reactive signal mirroring {@link #activeCount()}.
    public ReadableIntSignal activeCountSignal() {
        return activeCountSignal;
    }

    /// Reports whether any registered emitter is currently active.
    public boolean hasActiveEmitters() {
        for (int i = 0; i < emitters.size(); i++) {
            if (emitters.get(i).isActive()) {
                return true;
            }
        }
        return false;
    }

    /// Tight widget-local bounds covering all currently live particles.
    public Rect activeBounds() {
        return activeBounds;
    }

    /// Advances emitters, physics forces, custom updaters, and lifetime compaction by clamped {@code dtSeconds}.
    ///
    /// @return {@code true} if particle positions, colors, lifetimes, or counts changed visually
    public boolean step(float dtSeconds, float viewportWidth, float viewportHeight) {
        return stepInternal(dtSeconds, viewportWidth, viewportHeight, true);
    }

    /// Advances simulation state while optionally deferring {@link #activeCountSignal} publication.
    boolean stepInternal(float dtSeconds, float viewportWidth, float viewportHeight, boolean syncSignal) {
        attachment.checkThread();
        this.lastViewportWidth = Math.max(0f, viewportWidth);
        this.lastViewportHeight = Math.max(0f, viewportHeight);
        if (paused || isSuppressedByHost()) {
            return false;
        }
        float dt = Float.isFinite(dtSeconds) ? Math.clamp(dtSeconds, 0f, maxDeltaSeconds) : 0f;
        if (dt <= 0f) {
            return false;
        }

        simulationTime += dt;
        boolean changed = false;

        // Emit due particles before stepping so newly created particles do not teleport backwards.
        int emitterCount = emitters.size();
        for (int e = 0; e < emitterCount; e++) {
            ParticleEmitter emitter = emitters.get(e);
            int due = emitter.advance(dt);
            if (due > 0) {
                SpawnRegion region = emitter.region();
                Consumer<ParticleSpawnScope> spawner = emitter.spawner();
                for (int n = 0; n < due && activeCount < capacity; n++) {
                    region.sample(lastViewportWidth, lastViewportHeight, rng, sampleXY);
                    spawnSlot(sampleXY[0], sampleXY[1], spawner);
                    changed = true;
                }
            }
        }

        int forceCount = forces.size();
        @Nullable Consumer<ParticleUpdateScope> customUpdater = updater;
        float tNow = simulationTime;
        float minX = Float.POSITIVE_INFINITY;
        float minY = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY;
        float maxY = Float.NEGATIVE_INFINITY;

        int i = 0;
        while (i < activeCount) {
            float px = x[i];
            float py = y[i];
            float pvx = vx[i];
            float pvy = vy[i];
            float pax = ax[i];
            float pay = ay[i];
            float pDrag = drag[i];
            boolean killed = false;

            for (int f = 0; f < forceCount; f++) {
                switch (forces.get(f)) {
                    case ParticleForce.Gravity g -> {
                        pvx += g.gx() * dt;
                        pvy += g.gy() * dt;
                    }
                    case ParticleForce.Drag d -> {
                        float factor = (float) Math.exp(-d.coefficient() * dt);
                        pvx *= factor;
                        pvy *= factor;
                    }
                    case ParticleForce.Attractor a -> {
                        float dx = a.x() - px;
                        float dy = a.y() - py;
                        float soft = a.softening();
                        float distSq = dx * dx + dy * dy + soft * soft;
                        float inv = 1.0f / (distSq * (float) Math.sqrt(distSq));
                        float accel = a.strength() * inv * dt;
                        pvx += dx * accel;
                        pvy += dy * accel;
                    }
                    case ParticleForce.Turbulence turb -> {
                        float freq = turb.frequency();
                        float shift = tNow * turb.timeScale();
                        float nx = ParticleForce.valueNoise2D(px * freq + shift, py * freq);
                        float ny = ParticleForce.valueNoise2D(px * freq, py * freq + shift + 31.7f);
                        pvx += nx * turb.strength() * dt;
                        pvy += ny * turb.strength() * dt;
                    }
                    case ParticleForce.BoundsBounce b -> {
                        // Bounce checks execute after position integration below.
                    }
                }
            }

            pvx += pax * dt;
            pvy += pay * dt;
            if (pDrag > 0f) {
                float factor = (float) Math.exp(-pDrag * dt);
                pvx *= factor;
                pvy *= factor;
            }
            px += pvx * dt;
            py += pvy * dt;

            for (int f = 0; f < forceCount; f++) {
                if (forces.get(f) instanceof ParticleForce.BoundsBounce bounce) {
                    float rest = bounce.restitution();
                    if (lastViewportWidth > 0f) {
                        if (px < 0f) {
                            px = 0f;
                            pvx = Math.abs(pvx) * rest;
                        } else if (px > lastViewportWidth) {
                            px = lastViewportWidth;
                            pvx = -Math.abs(pvx) * rest;
                        }
                    }
                    if (lastViewportHeight > 0f) {
                        if (py < 0f) {
                            py = 0f;
                            pvy = Math.abs(pvy) * rest;
                        } else if (py > lastViewportHeight) {
                            if (bounce.killOnBottom()) {
                                killed = true;
                            } else {
                                py = lastViewportHeight;
                                pvy = -Math.abs(pvy) * rest;
                            }
                        }
                    }
                }
            }

            x[i] = px;
            y[i] = py;
            vx[i] = pvx;
            vy[i] = pvy;
            rotation[i] += angularVelocity[i] * dt;
            age[i] += dt;
            changed = true;

            if (!killed && customUpdater != null) {
                updateScope.begin(i, dt, lastViewportWidth, lastViewportHeight);
                try {
                    customUpdater.accept(updateScope);
                    killed = updateScope.isKilled();
                } finally {
                    updateScope.end();
                }
            }

            if (killed || age[i] >= lifetime[i] || !Float.isFinite(x[i]) || !Float.isFinite(y[i])) {
                swapRemove(i);
                continue;
            }

            // Expand tight conservative bounds using rotated half-extents.
            float t = Math.clamp(age[i] / lifetime[i], 0f, 1f);
            float scale = startScale[i] + (endScale[i] - startScale[i]) * t;
            float hw = width[i] * scale * 0.5f;
            float hh = height[i] * scale * 0.5f;
            float angle = rotation[i];
            float cos = Math.abs((float) Math.cos(angle));
            float sin = Math.abs((float) Math.sin(angle));
            float ex = cos * hw + sin * hh;
            float ey = sin * hw + cos * hh;
            float cx = x[i];
            float cy = y[i];
            minX = Math.min(minX, cx - ex);
            minY = Math.min(minY, cy - ey);
            maxX = Math.max(maxX, cx + ex);
            maxY = Math.max(maxY, cy + ey);
            i++;
        }

        activeBounds = activeCount == 0 ? Rect.EMPTY : Rect.ofLTRB(minX, minY, maxX, maxY);
        if (syncSignal) {
            syncActiveCountSignal();
        }
        return changed;
    }

    /// Initializes one new particle slot at {@code (sx, sy)} with clean defaults.
    private void spawnSlot(float sx, float sy, Consumer<ParticleSpawnScope> spawner) {
        int i = activeCount++;
        x[i] = sx;
        y[i] = sy;
        vx[i] = 0f;
        vy[i] = 0f;
        ax[i] = 0f;
        ay[i] = 0f;
        drag[i] = 0f;
        rotation[i] = 0f;
        angularVelocity[i] = 0f;
        width[i] = DEFAULT_SIZE;
        height[i] = DEFAULT_SIZE;
        startScale[i] = 1f;
        endScale[i] = 1f;
        age[i] = 0f;
        lifetime[i] = DEFAULT_LIFETIME_SECONDS;
        fadeIn[i] = 0f;
        fadeOut[i] = 0f;
        startColorRgba[i] = DEFAULT_COLOR_ABGR;
        endColorRgba[i] = DEFAULT_COLOR_ABGR;
        spriteIndex[i] = 0;
        spawnScope.begin(i);
        try {
            spawner.accept(spawnScope);
        } finally {
            spawnScope.end();
        }
    }

    /// Removes slot {@code i} in O(1) by overwriting it with the last active slot.
    private void swapRemove(int i) {
        int last = --activeCount;
        if (i == last) {
            return;
        }
        x[i] = x[last];
        y[i] = y[last];
        vx[i] = vx[last];
        vy[i] = vy[last];
        ax[i] = ax[last];
        ay[i] = ay[last];
        drag[i] = drag[last];
        rotation[i] = rotation[last];
        angularVelocity[i] = angularVelocity[last];
        width[i] = width[last];
        height[i] = height[last];
        startScale[i] = startScale[last];
        endScale[i] = endScale[last];
        age[i] = age[last];
        lifetime[i] = lifetime[last];
        fadeIn[i] = fadeIn[last];
        fadeOut[i] = fadeOut[last];
        startColorRgba[i] = startColorRgba[last];
        endColorRgba[i] = endColorRgba[last];
        spriteIndex[i] = spriteIndex[last];
    }

    /// Recomputes {@link #activeBounds} across all currently live particles.
    private void recomputeBounds() {
        if (activeCount == 0) {
            activeBounds = Rect.EMPTY;
            return;
        }
        float minX = Float.POSITIVE_INFINITY;
        float minY = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY;
        float maxY = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < activeCount; i++) {
            float t = Math.clamp(age[i] / lifetime[i], 0f, 1f);
            float scale = startScale[i] + (endScale[i] - startScale[i]) * t;
            float hw = width[i] * scale * 0.5f;
            float hh = height[i] * scale * 0.5f;
            float angle = rotation[i];
            float cos = Math.abs((float) Math.cos(angle));
            float sin = Math.abs((float) Math.sin(angle));
            float ex = cos * hw + sin * hh;
            float ey = sin * hw + cos * hh;
            float cx = x[i];
            float cy = y[i];
            minX = Math.min(minX, cx - ex);
            minY = Math.min(minY, cy - ey);
            maxX = Math.max(maxX, cx + ex);
            maxY = Math.max(maxY, cy + ey);
        }
        activeBounds = Rect.ofLTRB(minX, minY, maxX, maxY);
    }

    /// Updates {@link #activeCountSignal} when the live particle count changed.
    void syncActiveCountSignal() {
        if (activeCountSignal.peek() != activeCount) {
            activeCountSignal.set(activeCount);
        }
    }

    /// Reports whether {@link #activeCountSignal} differs from {@link #activeCount}.
    boolean needsActiveCountSync() {
        return activeCountSignal.peek() != activeCount;
    }

    /// Returns the attached widget's width if mounted and laid out, otherwise the last stepped width.
    private float viewportWidth() {
        @Nullable ParticleLayerWidget host = attachment.target();
        return host != null && host.layoutWidth() > 0f ? host.layoutWidth() : lastViewportWidth;
    }

    /// Returns the attached widget's height if mounted and laid out, otherwise the last stepped height.
    private float viewportHeight() {
        @Nullable ParticleLayerWidget host = attachment.target();
        return host != null && host.layoutHeight() > 0f ? host.layoutHeight() : lastViewportHeight;
    }

    /// Returns whether the attached layer currently suppresses motion.
    private boolean isSuppressedByHost() {
        @Nullable ParticleLayerWidget host = attachment.target();
        return host != null && host.isMotionSuppressed();
    }

    /// Attaches a mounted {@link ParticleLayerWidget} with transactional handoff support.
    void attach(ParticleLayerWidget widget) {
        attachment.attach(widget, widget);
    }

    /// Detaches {@code widget} if it matches the currently attached owner and mount generation.
    void detach(ParticleLayerWidget widget, org.glavo.oruto.core.MountId mountId) {
        attachment.detach(widget, mountId);
    }

    /// Notifies the attached widget that activity or spawn state changed.
    private void notifyHost(boolean paintNeeded) {
        @Nullable ParticleLayerWidget host = attachment.target();
        if (host != null) {
            host.onControllerActivityChanged(paintNeeded);
        }
    }
}
