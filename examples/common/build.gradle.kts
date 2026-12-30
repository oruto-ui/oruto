plugins {
    id("oruto.java-library")
}

dependencies {
    api(project(":oruto-i18n"))
    api(project(":oruto-app"))
    runtimeOnly(project(":oruto-image-png"))
    runtimeOnly(project(":oruto-image-qoi"))
    testRuntimeOnly(project(":oruto-render-cpu"))
}
