plugins {
    id("oruto.java-library")
}

dependencies {
    api(project(":oruto-spi"))
    compileOnly(libs.webimage.preview)
    testImplementation(project(":oruto-render-cpu"))
}
