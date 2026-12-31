plugins {
    id("oruto.java-library")
}

description = "Single-writer UI commits, component lifetimes, styles and animation"

dependencies {
    compileOnly(project(":oruto-svg"))
    api(project(":oruto-base"))
    api(project(":oruto-font"))
    api(project(":oruto-text"))
    implementation(project(":oruto-image"))
    api(project(":oruto-scene"))
    testImplementation(project(":oruto-render-cpu"))
    testImplementation(project(":oruto-test"))
    testRuntimeOnly(project(":oruto-image-png"))
}
