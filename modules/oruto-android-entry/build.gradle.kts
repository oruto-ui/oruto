plugins {
    id("oruto.java-library")
}

dependencies {
    api(project(":oruto-platform-android"))
    compileOnly(libs.graalvm.nativeimage)
}
