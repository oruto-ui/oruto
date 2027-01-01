plugins {
    id("oruto.java-library")
}

description = "Shared pure-Java OS input protocol helpers (Linux evdev, XKB keysyms, GameControllerDB, Steam Deck detection)"

dependencies {
    api(project(":oruto-spi"))
}
