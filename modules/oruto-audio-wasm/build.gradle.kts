plugins {
    id("oruto.java-library")
}

description = "Optional Web Audio API backend for GraalVM Web Image / Wasm builds"

dependencies {
    api(project(":oruto-audio"))
    compileOnly(libs.webimage.preview)
}

exportInternalsToTests("org.glavo.oruto.audio.wasm/org.glavo.oruto.audio.wasm.internal=org.glavo.oruto.audio.wasm.tests")
