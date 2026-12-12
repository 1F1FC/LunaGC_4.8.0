# v74：机关 Lua 回调场景上下文修复

从本机 `logs/latest.log` 定位并修复机关控制器的空指针，等待客户端验证后再上传仓库。

## 修复内容

日志中的元素矿石 `70510012` 在 `ElementRock.lua:9` 调用 `SetGadgetEnableInteract` 时，能力工作线程没有绑定 `SceneScriptManager`，导致切换交互状态失败、反复刷出空指针。另有植物或矿石受击后调用 `KillEntityByConfigId` 的同类异常。

- `EntityController` 的 `OnClientExecuteReq`、`OnBeHurt`、`OnDie` 和 `OnTimer` 统一在实体所属场景、分组和实体上下文中执行。
- 优先使用机关元数据或已加载的场景分组，玩家创建的无分组道具不会继承其他机关的分组。
- 暂时清除外层场景触发器参数，防止控制器误用其他触发器的信息。
- 回调成功、Lua 错误和 Java 异常均在 `finally` 中恢复原上下文；首次调用会清除现场，嵌套调用会恢复外层，避免线程复用串场景、残留实体引用。

保留 v73 的放置坐标、默认出生类型、晶蝶装置状态和界面交互修复。

## 验证与构建

`EntityControllerContextV74Test` 覆盖实际 Lua 交互开关、受击销毁、能力工作线程、四个回调入口、嵌套场景上下文恢复，以及 Lua/Java 报错后的清理。用保留的 v73 JAR 运行相同测试，10 项中 9 项失败；修复后 10 项通过。

完整回归 **1326 项通过，0 失败、0 错误、0 跳过**，JAR 构建使用 Java 17、Gradle 7.4.2。延续两项既有排除：会启动真实服务的 `GrasscutterTest`，以及本地自定义祈愿表与默认夹具不符的 `FeatureProtocolTest.defaultBannerTableLoadsAndAnswersTheWishEntry`；上述两项不计入 1326 项。JAR 差异仅有机关上下文代码与版本常量相关类，协议、依赖、打包默认数据均与 v73 逐字节一致。JAR 完整性、Java 17 字节码及编译输出一致性检查通过。详细结果见 `analysis/jar-build/login48-v74-validation.json`，构建日志为 `analysis/jar-build/login48-v74-final-build.log`。

SHA256：`1e54c58e8d99e9f896ca490952738d5fea8ba0713ad834b7fb23151fb6ab98ab`

成品为 `grasscutter-login48-v74.jar`，同时更新兼容入口 `grasscutter.jar`。`run-login48.cmd` 和 `start_config.cmd` 指向 v74。保留 v73 JAR、现有服务进程、运行配置与存档；本次未提交或推送 Git。

## 客户端验证

1. 在旧服务端输入 `stop`，退出后运行 `run-login48.cmd`，确认版本为 `2.0.8-local-v74`，然后重新登录。
2. 回到此前触发报错的元素矿石位置，重复原操作，检查交互提示能随机关状态出现、消失，日志不再新增该回调的空指针。
3. 用水元素攻击原本需要水元素处理的植物，检查采集或移除流程；切换场景后再操作其他机关，检查没有串场景异常。
4. 回归尘歌壶、烟花筒、晶蝶装置放置位置与装置界面。

这次验证覆盖日志中能够确认的调用链，游戏内效果仍需客户端复测；其他未提供复现步骤的问题不在本次已完成范围。
