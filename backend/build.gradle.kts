import org.gradle.api.tasks.SourceSetContainer
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile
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
val compileMetrics by tasks.registering(JavaCompile::class) {
    source(rootDir.resolve("../scripts/metrics/BackendMetrics.java"), rootDir.resolve("../tests/tooling/BackendMetricsSelfTest.java"))
    classpath = metricsTools
    destinationDirectory.set(layout.buildDirectory.dir("metrics-tools"))
    javaCompiler.set(javaToolchains.compilerFor { languageVersion.set(JavaLanguageVersion.of(21)) })
}
tasks.register<JavaExec>("codeMetrics") {
    dependsOn(":api:classes", ":fns-common:classes", ":integration-mocks:classes")
    dependsOn(compileMetrics)
    classpath = metricsTools + files(compileMetrics.flatMap { it.destinationDirectory })
    mainClass.set("BackendMetrics")
    args(rootDir.absolutePath, rootDir.resolve("../.metrics/backend-code.json").absolutePath)
    javaLauncher.set(javaToolchains.launcherFor { languageVersion.set(JavaLanguageVersion.of(21)) })
    outputs.upToDateWhen { false }
}
tasks.register<JavaExec>("metricsSelfTest") {
    dependsOn(compileMetrics)
    classpath = metricsTools + files(compileMetrics.flatMap { it.destinationDirectory })
    mainClass.set("BackendMetricsSelfTest")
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
        apply(plugin = "jacoco")
        extensions.configure<JacocoPluginExtension> { toolVersion = "0.8.14" }
        tasks.named<Test>("test") { finalizedBy("jacocoTestReport") }
        tasks.named<JacocoReport>("jacocoTestReport") {
            reports { xml.required.set(true); html.required.set(true) }
        }
        extensions.configure<SourceSetContainer> {
            named("test") { resources.setSrcDirs(listOf(rootDir.resolve("../tests/backend/${project.name}/resources"))) }
        }
        extensions.configure<KotlinJvmProjectExtension> {
            sourceSets.named("test") { kotlin.setSrcDirs(listOf(rootDir.resolve("../tests/backend/${project.name}/kotlin"))) }
            jvmToolchain(21)
            compilerOptions {
                jvmTarget.set(JvmTarget.JVM_21)
                freeCompilerArgs.addAll("-Xjsr305=strict", "-Xannotation-default-target=param-property")
            }
        }
    }

    tasks.withType<KotlinCompile>().configureEach {
        if (name == "compileTestKotlin") {
            // A new cache identity prevents reuse of incremental outputs from the former module-local roots.
            inputs.property("testSourceLayout", "tests/backend-v1")
        }
    }
    tasks.withType<Test>().configureEach {
        inputs.property("testOcrMode", System.getenv("TEST_OCR_MODE") ?: "host")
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

val verifyTestInventory by tasks.registering(Exec::class) {
    dependsOn(":api:test", ":fns-common:test", ":integration-mocks:test")
    commandLine("python3", rootDir.resolve("../tests/report.py").absolutePath)
}
tasks.named("test") { finalizedBy(verifyTestInventory) }
