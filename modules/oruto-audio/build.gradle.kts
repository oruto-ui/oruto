plugins {
    id("oruto.java-library")
}

description = "Pure-Java low-latency audio output contracts, lock-free ring buffer, WAV decoder, and zero-allocation mixer"

dependencies {
    api(project(":oruto-base"))
    api(project(":oruto-spi"))
}
