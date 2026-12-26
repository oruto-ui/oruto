plugins {
    id("oruto.java-library")
}

dependencies {
    api(project(":oruto-app"))
    api(project(":oruto-platform-wasm"))
    compileOnly(libs.webimage.preview)
}
