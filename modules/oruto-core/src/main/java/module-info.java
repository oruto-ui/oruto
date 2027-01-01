/// Single-writer UI commits and retained component lifetimes.
module org.glavo.oruto.core {
    requires static org.jetbrains.annotations;
    requires static org.glavo.oruto.svg;
    requires transitive org.glavo.oruto.base;
    requires transitive org.glavo.oruto.font;
    requires transitive org.glavo.oruto.text;
    requires org.glavo.oruto.image;
    requires transitive org.glavo.oruto.scene;

    uses org.glavo.oruto.spi.controller.ControllerProvider;
    exports org.glavo.oruto.core;
    exports org.glavo.oruto.core.host;
    exports org.glavo.oruto.core.component;
    exports org.glavo.oruto.core.environment;
    exports org.glavo.oruto.core.style;
    exports org.glavo.oruto.core.animation;
    exports org.glavo.oruto.core.layout;
    exports org.glavo.oruto.core.widgets;
    exports org.glavo.oruto.core.scene;
    exports org.glavo.oruto.core.scroll;
    exports org.glavo.oruto.core.input;
    exports org.glavo.oruto.core.dnd;
    exports org.glavo.oruto.core.focus;
    exports org.glavo.oruto.core.font;
    exports org.glavo.oruto.core.control;
    exports org.glavo.oruto.core.semantics;
    exports org.glavo.oruto.core.toast;
    exports org.glavo.oruto.core.undo;
    exports org.glavo.oruto.core.spec;
    exports org.glavo.oruto.core.task;
    exports org.glavo.oruto.core.data;
    exports org.glavo.oruto.core.interaction;
    exports org.glavo.oruto.core.saveable;
    exports org.glavo.oruto.core.adorner;
}
