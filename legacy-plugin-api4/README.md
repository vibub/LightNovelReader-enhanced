# 旧插件 API 4 运行时

`src/main/kotlin` 保存了引入 PotatoLib 测试夹具时的旧版 SDK 源码（Git 提交 `a49ee924`，与仓库同为 Apache-2.0）。这个版本使用 Navigation 2、旧书号与旧插件接口，不能加入应用类路径。

构建用旧 SDK 模块单独生成项目 DEX，再打包成应用资源 `legacy-plugin-api4.jar`。资源不会重复打包 Kotlin、Compose、Navigation 或 `:legacy-plugin-api4-contract` 的实现类。运行时将旧 SDK 与旧 APK 放进同一个类加载器，通过宿主加载的共享契约转换数据。冻结的 SDK 源码应保持与旧二进制一致，不跟随 `:api` 重构或发布。

兼容入口目前仅识别 `benchmark/src/main/assets/PotatoLib.lnrp` 的确切 SHA-256 指纹。它保留 `potato_lib` 数据源命名空间，适配书名和作者搜索、探索卡片、书籍详情、目录、章节正文与图片转换。旧 Navigation 2 页面、探索展开页和自定义探索界面不接入；旧设置写入插件专属命名空间。其他旧 API 4 包即使使用同一个版本号，也不能视为兼容。

本地可用 `:app:prepareDebugLegacyPluginRuntime`、`:app:prepareReleaseLegacyPluginRuntime` 验证资源生成；基准模块中的 `PluginScenarios` 检查旧包安装后能否在重启时注册数据源，以及停用后的清理。
