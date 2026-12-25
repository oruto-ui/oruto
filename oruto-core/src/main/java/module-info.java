/// Single-writer UI commits and retained component lifetimes.
module cloud.oruto.core {
    requires static org.jetbrains.annotations;
    requires transitive cloud.oruto.base;
    requires transitive cloud.oruto.font;
    requires transitive cloud.oruto.text;
    requires transitive cloud.oruto.image;
    requires transitive cloud.oruto.scene;
    requires transitive cloud.oruto.render.cpu;

    uses cloud.oruto.spi.controller.ControllerProvider;
    exports cloud.oruto.core;
    exports cloud.oruto.core.host;
    exports cloud.oruto.core.component;
    exports cloud.oruto.core.environment;
    exports cloud.oruto.core.style;
    exports cloud.oruto.core.animation;
    exports cloud.oruto.core.layout;
    exports cloud.oruto.core.widgets;
    exports cloud.oruto.core.scene;
    exports cloud.oruto.core.input;
    exports cloud.oruto.core.dnd;
    exports cloud.oruto.core.focus;
    exports cloud.oruto.core.font;
    exports cloud.oruto.core.control;
    exports cloud.oruto.core.semantics;
}
