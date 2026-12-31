plugins {
    id("oruto.java-library")
}

description = "Terminal themes and widget skins bridging oruto-tui and oruto-widgets"

dependencies {
    api(project(":oruto-tui"))
    api(project(":oruto-widgets"))
    testImplementation(project(":oruto-charts"))
}
