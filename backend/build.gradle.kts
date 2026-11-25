import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension

plugins {
    java
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.spring) apply false
    alias(libs.plugins.spring.boot) apply false
}

val metricsTools by configurations.creating
dependencies {
    metricsTools("org.ow2.asm:asm:9.8")
    metricsTools("org.jetbrains.kotlin:kotlin-compiler-embeddable:2.3.21")
}
tasks.register<JavaExec>("codeMetrics") {
    dependsOn(":api:classes", ":fns-common:classes", ":integration-mocks:classes")
    classpath = metricsTools
    mainClass.set(rootDir.resolve("../scripts/metrics/BackendMetrics.java").absolutePath)
    args(rootDir.absolutePath, rootDir.resolve("../.metrics/backend-code.json").absolutePath)
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) })
    outputs.upToDateWhen { false }
}
tasks.register<JavaExec>("metricsSelfTest") {
    classpath = metricsTools
    mainClass.set(rootDir.resolve("../scripts/metrics/BackendMetrics.java").absolutePath)
    args("--self-test")
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) })
}

tasks.register<Exec>("checkArchitecture") {
    dependsOn("codeMetrics")
    commandLine("python3", rootDir.resolve("../scripts/check_architecture.py").absolutePath)
}
tasks.named("check") { dependsOn("checkArchitecture") }

subprojects {
    group = "ru.smartcredit"
    version = "0.1.0"

    // Версии всех зависимостей фиксируются lock-файлами: ./gradlew resolveAndLockAll --write-locks
    dependencyLocking {
        lockAllConfigurations()
    }

    plugins.withId("org.jetbrains.kotlin.jvm") {
        extensions.configure<KotlinJvmProjectExtension> {
            jvmToolchain(21)
            compilerOptions {
                jvmTarget.set(JvmTarget.JVM_21)
                freeCompilerArgs.addAll("-Xjsr305=strict", "-Xannotation-default-target=param-property")
            }
        }
    }

    tasks.withType<Test>().configureEach {
        useJUnitPlatform()
        testLogging {
            events("failed")
            exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        }
    }

    tasks.register("resolveAndLockAll") {
        description = "Разрешает все конфигурации, чтобы записать lock-файлы (запускать с --write-locks)."
        notCompatibleWithConfigurationCache("резолвит конфигурации в момент выполнения")
        doFirst {
            require(gradle.startParameter.isWriteDependencyLocks) { "Запускайте с --write-locks" }
        }
        doLast {
            configurations.filter { it.isCanBeResolved }.forEach { it.resolve() }
        }
    }
}
