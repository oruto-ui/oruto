plugins {
    id("oruto.java-library")
}

description = "Pure-Java ICO icon and CUR cursor multi-image codec plugin"

dependencies {
    api(project(":oruto-image"))
    implementation(project(":oruto-image-bmp"))
    testRuntimeOnly(project(":oruto-image-png"))
}
