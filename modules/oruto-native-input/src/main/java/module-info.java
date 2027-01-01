/// Pure-Java OS input mapping, evdev, XKB keysym, and GameControllerDB helpers shared by native platform backends.
module org.glavo.oruto.nativeinput {
    requires static org.jetbrains.annotations;
    requires transitive org.glavo.oruto.spi;

    exports org.glavo.oruto.nativeinput.controller;
    exports org.glavo.oruto.nativeinput.input;
}
