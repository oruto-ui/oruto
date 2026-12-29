plugins {
    id("oruto.java-library")
}

dependencies {
    api(project(":oruto-app"))
    api(project(":oruto-render-cpu"))
    api(project(":oruto-render-gpu"))
    api(project(":oruto-platform-wasm"))
    compileOnly(libs.webimage.preview)
}
