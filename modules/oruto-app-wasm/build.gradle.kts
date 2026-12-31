plugins {
    id("oruto.java-library")
}

dependencies {
    api(project(":oruto-app"))
    implementation(project(":oruto-render-cpu"))
    implementation(project(":oruto-render-gpu"))
    api(project(":oruto-platform-wasm"))
    compileOnly(libs.webimage.preview)
}
