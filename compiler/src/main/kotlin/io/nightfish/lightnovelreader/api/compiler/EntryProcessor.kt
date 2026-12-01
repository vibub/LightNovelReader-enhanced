package io.nightfish.lightnovelreader.api.compiler

import com.google.devtools.ksp.processing.CodeGenerator
import com.google.devtools.ksp.processing.Dependencies
import com.google.devtools.ksp.processing.Resolver
import com.google.devtools.ksp.processing.SymbolProcessor
import com.google.devtools.ksp.symbol.KSAnnotated
import com.google.devtools.ksp.symbol.KSClassDeclaration

/**
 * 用于自动将注解了[io.nightfish.lightnovelreader.api.plugin.Plugin]与[io.nightfish.lightnovelreader.api.web.WebDataSource]注解的类的路径与元数据写入清单文件内
 */
class EntryProcessor(
    private val codeGenerator: CodeGenerator
) : SymbolProcessor {

    private fun generateManifest(
        pluginClass: String,
        apiVersion: Int,
        webDataSourceClassList: List<String>,
        dependencies: Dependencies
    ) {
        val file = codeGenerator.createNewFile(
            dependencies,
            "",
            "auto_register_manifest",
            "xml"
        )

        file.writer().use { writer ->
            writer.write(
                """
                <manifest xmlns:android="http://schemas.android.com/apk/res/android"
                          xmlns:tools="http://schemas.android.com/tools">
                    <application>
                    <meta-data android:name="lnr_plugin" android:value="$pluginClass" tools:node="merge"/>
                    <meta-data android:name="lnr_plugin_api_version" android:value="$apiVersion" tools:node="merge"/>
                    <meta-data android:name="lnr_web_data_source" android:value="${
                    webDataSourceClassList.joinToString(
                        separator = ";"
                    )
                }" tools:node="merge"/>
                    </application>
                </manifest>
                """.trimIndent()
            )
        }
    }

    /**
     * 注解处理器
     * 如果[io.nightfish.lightnovelreader.api.plugin.Plugin]注解不存在, 则跳过所有的处理
     */
    override fun process(resolver: Resolver): List<KSAnnotated> {
        val pluginAnnotationName = "io.nightfish.lightnovelreader.api.plugin.Plugin"
        val pluginSymbols = resolver
            .getSymbolsWithAnnotation(pluginAnnotationName)
            .filterIsInstance<KSClassDeclaration>()
            .toList()

        val webDataSourceSymbols = resolver
            .getSymbolsWithAnnotation("io.nightfish.lightnovelreader.api.web.WebDataSource")
            .filterIsInstance<KSClassDeclaration>()
            .toList()

        val pluginSymbol = pluginSymbols.firstOrNull { it.qualifiedName != null }
            ?: return emptyList()
        val pluginClass = pluginSymbol.qualifiedName?.asString() ?: return emptyList()
        val apiVersion = pluginSymbol.annotations
            .firstOrNull { it.annotationType.resolve().declaration.qualifiedName?.asString() == pluginAnnotationName }
            ?.arguments?.firstOrNull { it.name?.asString() == "apiVersion" }?.value as? Int
            ?: return listOf(pluginSymbol)

        val dataSourceClassList = webDataSourceSymbols.mapNotNull {
            it.qualifiedName?.asString()
        }

        val sourceFiles = (pluginSymbols + webDataSourceSymbols)
            .mapNotNull { it.containingFile }
            .distinct()
            .toTypedArray()

        generateManifest(
            pluginClass,
            apiVersion,
            dataSourceClassList,
            Dependencies(aggregating = true, *sourceFiles)
        )
        return emptyList()
    }
}
