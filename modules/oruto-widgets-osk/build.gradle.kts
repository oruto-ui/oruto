plugins {
    id("oruto.java-library")
}

description = "Optional theme-aware on-screen keyboard and pluggable pure-Java input method bar"

dependencies {
    api(project(":oruto-core"))
    implementation(project(":oruto-theme"))
    implementation(project(":oruto-widgets"))
    testImplementation(project(":oruto-test"))
    testImplementation(project(":oruto-widgets-editor"))
    testImplementation(project(":oruto-render-cpu"))
}
