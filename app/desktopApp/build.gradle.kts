import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    alias(libs.plugins.kotlinJvm)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

dependencies {
    implementation(project(":app:shared"))

    implementation(libs.compose.ui)
    implementation(libs.compose.components.resources)
    implementation(libs.kotlinx.coroutinesSwing)

    implementation(libs.compose.uiToolingPreview)
}

compose.resources {
    packageOfResClass = "com.manishsubah.freesetu.desktop.resources"
}

compose.desktop {
    application {
        mainClass = "com.manishsubah.freesetu.MainKt"

        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
            packageName = "FreeSetu"
            packageVersion = "1.0.0"

            windows {
                iconFile.set(project.file("icons/FreeSetu.ico"))
            }
            linux {
                iconFile.set(project.file("icons/FreeSetu.png"))
            }

            macOS {
                iconFile.set(project.file("icons/FreeSetu.icns"))
                bundleID = "com.manishsubah.freesetu"
                // macOS shows this text when it asks whether the app may use the local network.
                infoPlist {
                    extraKeysRawXml = """
                        <key>NSLocalNetworkUsageDescription</key>
                        <string>Free Setu needs the local network so your phone can find this computer.</string>
                        <key>NSBonjourServices</key>
                        <array><string>_freesetu._tcp</string><string>_freesetu-pair._tcp</string></array>
                    """
                }
            }
        }
    }
}
