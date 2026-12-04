import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("jvm")
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation(project(":core"))
    implementation(project(":reader-desktop"))
    implementation(project(":ui"))
    implementation(compose.desktop.currentOs)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.coroutines.swing)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(kotlin("test"))
    testImplementation(kotlin("test-junit"))
    testImplementation(libs.kotlinx.coroutines.test)
}

tasks.named<Copy>("processResources") {
    from(rootProject.file("i18n")) {
        into("i18n")
    }
}

compose.desktop {
    application {
        mainClass = "com.slereader.desktop.MainKt"
        jvmArgs("--add-modules=java.smartcardio")
        buildTypes.release.proguard {
            // ProGuard 7.8 bytecode optimization corrupts StackMapTable frames on Kotlin 2.x +
            // Compose inline value classes (Color / TextUnit), causing VerifyError on release builds.
            optimize.set(false)
        }
        nativeDistributions {
            targetFormats(TargetFormat.Deb, TargetFormat.Msi, TargetFormat.Exe, TargetFormat.Dmg)
            packageName = "editsle"
            packageVersion = "1.0.0"
            modules("java.smartcardio")
            linux {
                iconFile.set(project.file("src/main/resources/assets/logo.png"))
                shortcut = true
                menuGroup = "Utility"
                appCategory = "Utility"
            }
            windows {
                iconFile.set(project.file("src/main/resources/assets/logo.ico"))
                menuGroup = "editsle"
                shortcut = true
                perUserInstall = true
                upgradeUuid = "7e52c81a-4b4e-4b7f-9b29-5e2b4b1a0c01"
            }
            macOS {
                iconFile.set(project.file("src/main/resources/assets/logo.icns"))
            }
        }
    }
}
