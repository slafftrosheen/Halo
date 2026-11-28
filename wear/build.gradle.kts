plugins { alias(libs.plugins.android.application) }
android {
    namespace = "com.halo.wear"
    compileSdk = 37
    defaultConfig {
        applicationId = "com.aistudio.braintool.xkqzps"
        minSdk = 30
        targetSdk = 37
        versionCode = 3
        versionName = "1.0-beta.1"
    }
    signingConfigs {
        val key = file("${rootDir}/debug.keystore")
        if (key.exists()) getByName("debug") { storeFile = key; storePassword = "android"; keyAlias = "androiddebugkey"; keyPassword = "android" }
    }
}
dependencies { implementation("com.google.android.gms:play-services-wearable:20.0.1") }

val copyWearApkToReleases by tasks.registering(Copy::class) {
    dependsOn("packageDebug")
    from(layout.buildDirectory.file("outputs/apk/debug/wear-debug.apk"))
    into(rootProject.layout.projectDirectory.dir("releases"))
    rename("wear-debug.apk", "halo-beta-wear.apk")
}
tasks.matching { it.name == "assembleDebug" }.configureEach { finalizedBy(copyWearApkToReleases) }
