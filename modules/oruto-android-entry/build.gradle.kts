plugins {
    id("oruto.java-library")
}

dependencies {
    implementation(project(":oruto-platform-android"))
    compileOnly(libs.graalvm.nativeimage)
}
