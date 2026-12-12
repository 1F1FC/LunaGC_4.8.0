# v66 本地候选修复版

基于本地 v65，修复最新日志中反复出现的 `SLC_Constellation_AbilityReady` 临时变量接口报错。等待客户端验证后再上传仓库。

## 修改

- 实现 `ChangeGroupTempValue`，替换 `SetGroupTempValue`、`GetGroupTempValue` 的空实现。星象机关的就绪数量、旋转数量等临时计数可以保存、读取和增减。
- 支持空选项表、`group_id = 0` 使用当前组，以及显式指定 `group_id`。
- 状态由当前场景的 `SceneScriptManager` 管理，按组隔离，卸载组时清除；不写入数据库，也不存放在可能被其他场景共享的 `SceneGroup` 上。
- 增减使用并发 Map 的原子合并，避免多个机关同时就绪时丢失计数。缺少场景或组上下文时写入返回失败，读取返回默认零值。
- `run-login48.cmd` 和 `start_config.cmd` 指向 `grasscutter-login48-v66.jar`；同步更新 `grasscutter.jar`，供 `run-java17.cmd` 使用。

原始证据为 `logs/latest.log` 中 `SLC_Constellation_AbilityReady` 的 `script:177 attempt to call nil`，对应 `resources/Scripts/Common/V2_8/ConstellationMachine.lua` 第 177 行调用缺失的 `ChangeGroupTempValue`。此前设置和读取接口仅输出警告并返回零，因此只补缺失方法仍不能正确保留机关状态。

本次修复覆盖临时变量调用和存储。星象机关完整解谜还依赖平台路径、装置状态和场景资源，需客户端实测。日志中的其他 Lua 空值报错、缺失场景脚本、UID.luac 和 handbook.html 缺失未在本次修复范围内；尚未收到本次具体游戏现象和复现步骤，不能据此认定所有 bug 已解决。

## 验证

- Java 17 编译与 JAR 打包成功。
- 1189 项测试通过，失败、错误、跳过均为 0。新增 7 项测试覆盖读写、增减、跨组与跨场景隔离、组卸载清理、无上下文、并发计数，以及通过 LuaJ 实际调用机关就绪逻辑。
- 延续 v65 两项排除：会启动真实服务的 `GrasscutterTest`，以及现有自定义祈愿表与默认夹具不匹配的 `FeatureProtocolTest.defaultBannerTableLoadsAndAnswersTheWishEntry`。它们不计入上述测试数。
- 构建中的 Spotless 对 `ScriptLib.java` 和新测试报告格式不收敛并跳过；这不是完整格式检查通过的声明。编译和测试均成功。
- JAR CRC、文件清单、Java 17 字节码、编译输出一致性检查通过。与 v65 相比仅变更两个运行类和三个包含版本号的类；依赖、协议和默认资源保持一致。
- `run-login48.cmd -v`、`run-java17.cmd -v` 均输出 `2.0.8-local-v66`，退出码 0；版本检查不代表完整开服与客户端验证。
- 保留 v65 JAR 与现有配置，没有提交、推送或自动重启服务。

产物：`grasscutter-login48-v66.jar`；`grasscutter.jar` 与之相同。

SHA256：`3a81546ef306f2dea2465573f20ddf7ca908d12527b78c65f1b64bdcd7734803`

构建日志：`analysis/jar-build/login48-v66-final-build.log`

校验报告：`analysis/jar-build/login48-v66-validation.json`

## 客户端复测

1. 若旧服务仍在运行，先在控制台执行 `stop`，再启动 `run-login48.cmd`。
2. 进入此前触发星象机关报错的地点，等待所有机关加载，检查日志是否仍出现 `SLC_Constellation_AbilityReady` 报错。
3. 攻击、旋转机关，等待转动完成，再次交互；检查连接光线、旋转限制和解谜结果。
4. 离开该区域后返回，重新加载机关，检查临时计数重新初始化；再做一次重登验证。
5. 回归验证此前 v65 的纪行、口袋锚点、图书和观景点。

若仍有问题，记录具体地点、操作步骤、现象和对应日志时间。客户端验证通过后再上传到 `luna` 远程（`https://github.com/1F1FC/LunaGC_4.8.0.git`）。
