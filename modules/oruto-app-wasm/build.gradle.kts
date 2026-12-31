plugins {
    id("oruto.java-library")
}

dependencies {
    api(project(":oruto-core"))
    api(project(":oruto-scene"))
    implementation(project(":oruto-app"))
    implementation(project(":oruto-render-cpu"))
    implementation(project(":oruto-render-gpu"))
    api(project(":oruto-platform-wasm"))
}
