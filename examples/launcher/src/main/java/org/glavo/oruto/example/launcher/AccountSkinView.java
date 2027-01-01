package org.glavo.oruto.example.launcher;

import java.util.Arrays;
import java.util.List;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.component.WidgetSpec;
import org.glavo.oruto.core.widgets.AdaptivePair;
import org.glavo.oruto.core.widgets.Box;
import org.glavo.oruto.core.widgets.Flex;
import org.glavo.oruto.core.widgets.Switch;
import org.glavo.oruto.core.widgets.Wrap;
import org.glavo.oruto.scene3d.OrbitCameraController;
import org.glavo.oruto.scene3d.Viewport3D;
import org.glavo.oruto.scene3d.math.Vec3;
import org.glavo.oruto.widgets.ActionButton;
import org.glavo.oruto.widgets.ComboBox;
import org.glavo.oruto.widgets.TextField;
import org.jetbrains.annotations.NotNullByDefault;
import static org.glavo.oruto.example.launcher.LauncherModels.*;
import static org.glavo.oruto.example.launcher.LauncherUI.*;

/// Account roster and motion-aware voxel studio.
@NotNullByDefault
final class AccountSkinView {
    /// Window UI.
    private final LauncherUI ui;
    /// Active profile repository.
    private final LauncherStore store;
    /// Shared portraits.
    private final LauncherAssets assets;
    /// Retained camera, independent of the active outfit.
    final OrbitCameraController camera = new OrbitCameraController(Vec3.ZERO, 56, 0.31f, 0.12f, 39).distanceBounds(24, 95);
    /// Animation selection.
    final Signal<CharacterPose> pose = Signal.of(CharacterPose.STATIC);
    /// Time advances only while visible.
    private final Signal<Float> time = Signal.of(0f);
    /// Invalidates the cached camera after a manual reset.
    private final Signal<Integer> resets = Signal.of(0);
    /// Cached meshes and materials.
    private final VoxelCharacterRig3D rig = new VoxelCharacterRig3D();

    /// Binds the studio to one window.
    AccountSkinView(LauncherUI ui, LauncherAssets assets) {
        this.ui = ui;
        store = ui.store;
        this.assets = assets;
    }

    /// Stacks the roster above the stage on narrow screens.
    WidgetSpec build() {
        var m = ui.m();
        var roster = ui.card(ui.heading(m.profiles()), Switch.of(store.accounts, profiles ->
                Flex.column(profiles.stream().map(a -> row(assets.avatar(a.skin()).fixedSize(40, 40),
                        Flex.grow(1, column(choice(a.name(), () -> store.selectedAccountId.get() == a.id(),
                                () -> store.selectAccount(a.id())), ui.note(ui.kind(a.kind()))).gap(3)))).toList()).gap(14)),
                primary(m.addAccount(), () -> edit(false)),
                bar(ActionButton.of(m.rename(), () -> edit(true)), ActionButton.of(m.remove(), () ->
                        ui.confirm(m.remove() + " · " + store.account().name(), m.remove(), store::removeAccount))
                        .disabled(Signal.computedBoolean(() -> store.accounts.get().size() == 1))));
        var studio = ui.card(row(Flex.grow(1, ui.heading(m.studio())), ActionButton.of(m.resetCamera(), () -> {
                    camera.reset();
                    resets.update(i -> i + 1);
                })), Box.of(stage()).height(328).cornerRadius(14).clipContent(true),
                ui.note(m.orbitHint()),
                Wrap.create().gap(6).children(Arrays.stream(CharacterSkinPreset.values())
                        .map(skin -> choice(skinName(skin), () -> store.account().skin() == skin, () ->
                                store.updateAccount(a -> outfit(a, skin, a.arms(), a.outer(), a.cape())))).toList()),
                bar(Box.of(ComboBox.controlled(List.of(ArmModel.values()),
                                model -> model == ArmModel.CLASSIC ? m.classic() : m.slim(),
                                Signal.computed(() -> store.account().arms()), model ->
                                        store.updateAccount(a -> outfit(a, a.skin(), model, a.outer(), a.cape())))).width(160),
                        check(m.outer(), () -> store.account().outer(), v ->
                                store.updateAccount(a -> outfit(a, a.skin(), a.arms(), v, a.cape()))),
                        check(m.cape(), () -> store.account().cape(), v ->
                                store.updateAccount(a -> outfit(a, a.skin(), a.arms(), a.outer(), v)))),
                Wrap.create().gap(6).children(Arrays.stream(CharacterPose.values()).map(p ->
                        choice(poseName(p), () -> pose.get() == p, () -> setPose(p))).toList()));
        return page(AdaptivePair.of(750, roster, studio).weights(3, 7).gap(16));
    }

    /// Changes pose and requests frames only when motion is allowed.
    void setPose(CharacterPose value) {
        pose.set(value);
        if (value != CharacterPose.STATIC) store.context.session().runtime().notifyTickerActive();
    }

    /// Deactivation physically unregisters the ticker.
    private WidgetSpec stage() {
        return () -> {
            var viewport = Viewport3D.orbit(camera, view -> {
                resets.get();
                var a = store.account();
                return rig.buildScene(view, a.skin(), a.arms(), a.outer(), a.cape(), pose.get(), time.get());
            }).testTag("skin-stage").materialize();
            viewport.whenActive(scope -> new LauncherClock(viewport.runtime(), scope,
                    () -> pose.peek() != CharacterPose.STATIC && viewport.animationsEnabled(),
                    dt -> time.update(t -> t + (float) dt)));
            return viewport;
        };
    }

    /// Retains identity when changing outfit details.
    private static AccountProfile outfit(AccountProfile a, CharacterSkinPreset skin, ArmModel model, boolean outer, boolean cape) {
        return new AccountProfile(a.id(), a.name(), a.kind(), a.provider(), skin, model, outer, cape);
    }

    /// Validates names and simulated providers without collecting credentials.
    private void edit(boolean rename) {
        var m = ui.m();
        var name = Signal.of(rename ? store.account().name() : "");
        var kind = Signal.of(AccountKind.OFFLINE);
        var provider = Signal.of("");
        var valid = Signal.computedBoolean(() -> !name.get().isBlank() && name.get().strip().length() <= 24
                && store.accounts.get().stream().noneMatch(a -> (!rename || a.id() != store.selectedAccountId.get())
                && a.name().equalsIgnoreCase(name.get().strip()))
                && switch (kind.get()) {
                    case OFFLINE -> true;
                    case CLOUD -> provider.get().matches("[^ @]+@[^ @]+");
                    case CUSTOM_AUTH -> provider.get().matches("[a-zA-Z0-9.-]+");
                });
        ui.show(rename ? m.rename() : m.addAccount(), column(
                TextField.controlled(name, name::set).placeholder(m.profileName()),
                rename ? Box.empty() : ComboBox.controlled(List.of(AccountKind.values()), ui::kind, kind, kind::set),
                Switch.of(kind, k -> k == AccountKind.OFFLINE ? Box.empty() :
                        TextField.controlled(provider, provider::set).placeholder(k == AccountKind.CLOUD ? m.email() : m.server())),
                ui.note(m.nameHint()),
                ui.actions(m.save(), () -> {
                    if (rename) store.updateAccount(a -> new AccountProfile(a.id(), name.peek().strip(), a.kind(),
                            a.provider(), a.skin(), a.arms(), a.outer(), a.cape()));
                    else store.addAccount(name.peek(), kind.peek(), kind.peek() == AccountKind.OFFLINE ? "" : provider.peek());
                    ui.close();
                }, valid::get)));
    }

    /// Localized outfit names.
    private String skinName(CharacterSkinPreset skin) {
        return switch (skin) {
            case ADVENTURER -> ui.m().adventurer();
            case EXPLORER -> ui.m().explorer();
            case KNIGHT -> ui.m().knight();
            case MAGE -> ui.m().mage();
        };
    }

    /// Localized motion choices.
    private String poseName(CharacterPose p) {
        return switch (p) {
            case STATIC -> ui.m().still();
            case IDLE -> ui.m().idle();
            case WALK -> ui.m().walk();
            case WAVE -> ui.m().wave();
            case RUN -> ui.m().runPose();
        };
    }
}
