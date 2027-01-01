plugins {
    id("oruto.java-library")
}

description = "Optional pure-Java theme-aware file chooser widget and fallback FileDialogCapability host"

dependencies {
    api(project(":oruto-core"))
    implementation(project(":oruto-theme"))
    implementation(project(":oruto-widgets"))
    implementation(project(":oruto-widgets-collection"))
    testImplementation(project(":oruto-test"))
    testImplementation(project(":oruto-render-cpu"))
}
