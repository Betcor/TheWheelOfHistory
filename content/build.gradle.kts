plugins {
    id("kolo.java-library")
}

dependencies {
    // Модель контенту й винятки — у рушії; тут лише завантаження YAML і перевірки між файлами.
    api(project(":engine"))
    implementation(libs.jackson.databind)
    implementation(libs.jackson.dataformat.yaml)
}

tasks.named<Test>("test") {
    // Чисті тести без спільного стану: класи йдуть паралельно в одній JVM без витрат на зайві процеси.
    val threads = (Runtime.getRuntime().availableProcessors() / 3).coerceIn(2, 4)
    maxHeapSize = "1g"
    systemProperty("junit.jupiter.execution.parallel.enabled", "true")
    systemProperty("junit.jupiter.execution.parallel.mode.default", "same_thread")
    systemProperty("junit.jupiter.execution.parallel.mode.classes.default", "concurrent")
    systemProperty("junit.jupiter.execution.parallel.config.strategy", "fixed")
    systemProperty("junit.jupiter.execution.parallel.config.fixed.parallelism", threads.toString())
}
