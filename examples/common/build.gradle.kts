plugins {
    id("oruto.java-library")
}

val mongolianFontAsset = configurations.create("mongolianFontAsset") {
    isCanBeConsumed = false
}
val mongolianFontLicense = configurations.create("mongolianFontLicense") {
    isCanBeConsumed = false
}

dependencies {
    api(project(":oruto-i18n"))
    api(project(":oruto-app"))
    runtimeOnly(project(":oruto-image-png"))
    runtimeOnly(project(":oruto-image-qoi"))
    testRuntimeOnly(project(":oruto-render-cpu"))
    mongolianFontAsset(project(path = ":oruto-font", configuration = "mongolianFontAsset"))
    mongolianFontLicense(project(path = ":oruto-font", configuration = "mongolianFontLicense"))
}

tasks.processResources {
    from(mongolianFontAsset) {
        into("org/glavo/oruto/example/common/fonts")
    }
    from(mongolianFontLicense) {
        into("org/glavo/oruto/example/common/fonts")
    }
}
