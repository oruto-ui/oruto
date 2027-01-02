plugins {
    id("oruto.java-library")
}

dependencies {
    api(project(":oruto-base"))
    api(project(":oruto-image"))
    api(project(":oruto-spi"))
    api(project(":oruto-scene"))
    api(project(":oruto-core"))
    api(project(":oruto-render-gpu"))
    testImplementation(project(":oruto-print"))
    testImplementation(project(":oruto-test"))
    testRuntimeOnly(project(":oruto-image-png"))
    testRuntimeOnly(project(":oruto-image-jpeg"))
    testRuntimeOnly(project(":oruto-image-qoi"))
}
