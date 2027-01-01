plugins {
    id("oruto.java-library")
}

dependencies {
    api(project(":oruto-i18n"))
    api(project(":oruto-app"))
    runtimeOnly(project(":oruto-image-png"))
    runtimeOnly(project(":oruto-image-qoi"))
    testRuntimeOnly(project(":oruto-render-cpu"))
}

configurations.consumable("mongolianFontAsset") {
    outgoing.artifact(layout.projectDirectory.file("src/main/resources/org/glavo/oruto/example/common/fonts/NotoSansMongolian-Regular.ttf"))
}

configurations.consumable("mongolianFontLicense") {
    outgoing.artifact(layout.projectDirectory.file("src/main/resources/org/glavo/oruto/example/common/fonts/OFL.txt"))
}
