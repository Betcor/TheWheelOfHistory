plugins {
    id("kolo.java-library")
}

dependencies {
    // Рушій — нижній шар: модель контенту живе в ньому, завантажувач (модуль content) залежить від рушія.
    implementation(libs.jts.core)
}

tasks.named<Test>("test") {
    // Чисті детерміновані тести без спільного стану: класи йдуть паралельно в одній JVM.
    val threads = (Runtime.getRuntime().availableProcessors() / 3).coerceIn(2, 4)
    maxHeapSize = "1g"
    systemProperty("junit.jupiter.execution.parallel.enabled", "true")
    systemProperty("junit.jupiter.execution.parallel.mode.default", "same_thread")
    systemProperty("junit.jupiter.execution.parallel.mode.classes.default", "concurrent")
    systemProperty("junit.jupiter.execution.parallel.config.strategy", "fixed")
    systemProperty("junit.jupiter.execution.parallel.config.fixed.parallelism", threads.toString())
}
