plugins {
    id("oruto.java-library")
}

dependencies {
    api(project(":oruto-spi"))
    implementation(project(":oruto-gpu-web"))
    compileOnly(libs.webimage.preview)
    testImplementation(project(":oruto-render-cpu"))
}
