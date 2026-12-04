# Guise 开发结构

Guise 由管理应用 `:app` 和运行时库 `:hook` 组成。两者打包在同一 APK 中，配置通过 libxposed 远程偏好传给已授权的进程。

| 位置 | 职责 |
| --- | --- |
| [应用 UI](../app/src/main/kotlin/io/github/lecheeel/guise/ui) | Compose 页面、预测性返回、导航和草稿状态。类型安全路由集中在 `GuiseNavigation.kt`。 |
| [应用数据](../app/src/main/kotlin/io/github/lecheeel/guise/data) | 持久化、采集记录和配置文档的读写。 |
| [框架客户端](../app/src/main/kotlin/io/github/lecheeel/guise/client) | 框架连接、作用域申请、配置发布和 API 102 热重载。 |
| [共享配置模型](../hook/src/main/kotlin/io/github/lecheeel/guise/hook/profile) | 管理端和目标进程共享的配置、作用域规则和 Hook 选择。 |
| [运行时 Hook](../hook/src/main/kotlin/io/github/lecheeel/guise/hook/hooker) | 应用进程和设备服务中的实际 Hook。`HookEntry` 负责进程分发和热重载生命周期。 |
| [Debug 源集](../app/src/debug) | 只在 Debug APK 打包的 ADB 接口。 |

## 配置编辑与模板

- [配置编辑器](../app/src/main/kotlin/io/github/lecheeel/guise/ui/screen/profile/editor) 包含通用、设备及单应用共用的字段合同、分组、草稿和编辑组件。`ProfileFieldGroups.kt` 定义各类配置展示的分组。增加字段时，在对应的字段文件接入取值、校验和写入，再核对所属分组。
- [模板库](../app/src/main/kotlin/io/github/lecheeel/guise/ui/screen/profile/template) 包含导航、列表、预览、导入和二维码入口。模板复用字段合同。导入先解析并展示预览，确认后由模板库写入。
- [模板与备份数据](../app/src/main/kotlin/io/github/lecheeel/guise/data/repository/profile) 维护文件格式和存储。导航键、配置 JSON 字段和模板 ID 关系到已有数据和草稿的恢复。

## 环境采集与回放

- [数据层](../app/src/main/kotlin/io/github/lecheeel/guise/data/environment) 负责采集、保存、读取以及将记录映射成回放配置。
- [页面层](../app/src/main/kotlin/io/github/lecheeel/guise/ui/screen/environment) 负责启动、停止、导出和浏览。`EnvironmentReadings.kt` 展示采集字段，`EnvironmentReplayActions.kt` 处理回放控制及覆盖范围。
- [设备服务 Hook](../hook/src/main/kotlin/io/github/lecheeel/guise/hook/hooker/device) 处理设备侧数据。回放复用框架的配置同步、作用域申请和热重载。
