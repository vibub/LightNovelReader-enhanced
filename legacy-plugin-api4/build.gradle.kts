import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.JvmDefaultMode

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
    id("kotlin-parcelize")
}

android {
    namespace = "io.nightfish.lightnovelreader.legacy.runtime"
    compileSdk = 37
    defaultConfig { minSdk = 24 }

    buildFeatures { compose = true }
    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin.compilerOptions {
    jvmTarget = JvmTarget.JVM_17
    // 旧二进制仍会调用 Kotlin 生成的 DefaultImpls。
    jvmDefault = JvmDefaultMode.ENABLE
}

dependencies {
    coreLibraryDesugaring(libs.desugar.jdk.libs)
    implementation(project(":legacy-plugin-api4-contract"))
    implementation(libs.kotlin.result)
    implementation(libs.kotlin.result.coroutines)
    implementation(platform(libs.compose.bom))
    implementation(libs.androidx.foundation)
    implementation(libs.compose.ui.graphics)
    implementation(libs.androidx.runtime)
    implementation(libs.compose.material3)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.legacy.navigation.compose)
    implementation(libs.dom4j)
}

// 仅导出当前模块的 DEX，不能把宿主共享依赖打入旧 SDK。
val projectDex = tasks.matching { it.name == "mergeProjectDexDebug" }
abstract class ExportLegacyPluginDex : DefaultTask() {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val dexDirectories: ConfigurableFileCollection

    @get:OutputFile
    abstract val archive: RegularFileProperty

    @TaskAction
    fun export() {
        // AGP 调试构建会在多个桶目录中分别产生同名的 classes.dex。
        val dexFiles = dexDirectories.asFileTree.matching { include("**/*.dex") }.files
            .sortedWith(compareBy({ it.parentFile.name }, { it.name }))
        check(dexFiles.isNotEmpty()) { "未找到旧插件运行时的 DEX" }
        val target = archive.get().asFile
        target.parentFile.mkdirs()
        ZipOutputStream(target.outputStream().buffered()).use { zip ->
            dexFiles.forEachIndexed { index, dex ->
                val name = if (index == 0) "classes.dex" else "classes${index + 1}.dex"
                zip.putNextEntry(ZipEntry(name).apply { time = 0L })
                dex.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
    }
}

val exportLegacyPluginDex by tasks.registering(ExportLegacyPluginDex::class) {
    dexDirectories.from(projectDex)
    archive.set(layout.buildDirectory.file("legacy-plugin-runtime/legacy-plugin-api4.jar"))
}

configurations.create("legacyPluginDex") {
    isCanBeResolved = false
    isCanBeConsumed = true
    outgoing.artifact(exportLegacyPluginDex.flatMap { it.archive }) {
        builtBy(exportLegacyPluginDex)
    }
}
