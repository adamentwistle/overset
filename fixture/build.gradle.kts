// A tiny app used only for testing. Installing version 2 over version 1 plays the part of an app update.
plugins { id("com.android.application") }

val build = (findProperty("fixtureVersion") as String? ?: "1").toInt()

android {
    namespace = "app.overset.fixture"
    compileSdk = 36
    buildToolsVersion = "36.0.0"
    defaultConfig { minSdk = 26; targetSdk = 36; versionCode = build; versionName = "$build.0" }
    sourceSets["main"].res.srcDirs("src/main/res", "src/v$build/res")
}
