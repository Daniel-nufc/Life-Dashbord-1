import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Reines Kotlin ohne Android: Bildanalyse und Führung. Läuft deshalb auch im Test auf echten Fotos.
plugins {
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    // Gleiche Programmierschnittstelle wie onnxruntime-android; die App bringt ihre eigene Ausgabe mit.
    compileOnly(libs.onnxruntime.jvm)
    testImplementation(libs.onnxruntime.jvm)
    testImplementation(kotlin("test"))
}

tasks.test {
    useJUnitPlatform()
    systemProperty("models.dir", rootProject.file("app/src/main/assets").absolutePath)
    // Optional: eigene Fotos auswerten und das Ergebnis als Bild ansehen
    listOf("photos.dir", "photos.out", "looks.dir", "insta.dir", "find.dir", "find.debug", "fresh.dir", "faces.dir", "series.dir", "cut.list", "cut.out", "cut.pace", "cut.random", "cut.scan", "cut.fit").forEach { key ->
        providers.gradleProperty(key).orNull?.let { systemProperty(key, it); outputs.upToDateWhen { false } }
    }
    testLogging.showStandardStreams = true
    // Auf GitHub sieht man nur diese Ausgabe: Woran es lag, soll dabeistehen
    testLogging.exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
}
