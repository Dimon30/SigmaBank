plugins {
    alias(libs.plugins.kotlin.jvm)
}

// Общие для сервера и симулятора форматы ФНС: реквизиты, ОКВЭД, выписки ЕГРЮЛ/ЕГРИП.
// Чистый Kotlin без Spring — модуль описывает формат, а не транспорт.
dependencies {
    implementation(platform(libs.spring.boot.bom))

    testImplementation("org.junit.jupiter:junit-jupiter")
    testImplementation("org.assertj:assertj-core")
    testRuntimeOnly(libs.junit.platform.launcher)
}
