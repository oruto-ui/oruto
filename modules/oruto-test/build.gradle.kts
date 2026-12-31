plugins {
    id("oruto.java-library")
}

description = "Deterministic headless test platform and pixel assertions"

dependencies {
    api(project(":oruto-core"))
    implementation(project(":oruto-render-cpu"))
    api(project(":oruto-image"))
    implementation(project(":oruto-image-png"))
    testImplementation(project(":oruto-render-cpu"))
}
