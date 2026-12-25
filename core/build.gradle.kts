plugins { kotlin("jvm") }

kotlin {
    compilerOptions {
        allWarningsAsErrors = true
        jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17
    }
}
java { targetCompatibility = JavaVersion.VERSION_17; sourceCompatibility = JavaVersion.VERSION_17 }

dependencies { testImplementation(kotlin("test-junit")) }

tasks.test {
    // Optional real-world tables: -Darsc.old=... -Darsc.new=...
    systemProperty("arsc.old", System.getProperty("arsc.old") ?: "")
    systemProperty("arsc.new", System.getProperty("arsc.new") ?: "")
    maxHeapSize = "512m"
    testLogging { showStandardStreams = true; events("failed") }
}
