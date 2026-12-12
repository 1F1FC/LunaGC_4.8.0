# 活动开启后进场卡在最后一格岩元素（v33）

客户端在 2026-11-21 14:25、14:26 两次登录时，场景加载到 UIInit 0.94 后停止。
服务端均已收到 READY、INIT、DONE，没有对应处理器异常。
对运行中 Java PID 20680 的只读线程快照也没有显示收包线程阻塞或死锁。

客户端日志中的实际异常为：

```text
NullReferenceException
CJPHKGDGAAK.GCGGOHPAJPM
CJPHKGDGAAK.AHHLLEMDJLH
... ActorManager.PostInitLuaGlobal
```

该组件在初始化 UI 时查询类型 4802 的童话国活动。当前配置开放了活动 2032，
服务端已发送其基础信息，但旧 Java 协议模型没有 4.8 的 `fairy_tales_detail_info`，
默认活动处理器也不提供这个详情。客户端原生函数 0x41f14a0 在 0x41f15ec 查询
类型 0x12c2（4802），然后要求详情 oneof 为 0x468（1128）。缺少对象时在
0x41f160c 抛异常，无法完成后续 PostLua／PostReady，形成最后一格加载卡住。

v33 在出站 `ActivityInfo` 转换后，为类型 4802 补齐原生详情对象
`KJIKDLAMHEN`（tag 1128），并初始化其中的子详情 `CDHBMGHGHGI`（tag 9）。
集合初始为空，解锁及完成标志保持 false；已有详情不被覆盖。
活动查询回复和活动更新通知共用同一转换路径，因此均包含这个必需对象。
其余活动类型的消息保持原有转换结果。

这是一项活动基础详情的兼容修复。活动玩法、关卡、奖励进度仍依赖相应实现，
不会通过填充空详情赋予解锁或完成状态。当前外置活动配置和排期保持原样。
没有修改客户端或玩家数据库，也没有切换玩家场景来避开异常。

`ActivitySceneLoadingProtocolTest` 使用原始客户端描述符验证 oneof 的存在、
子详情初始化、标志与集合、查询／通知一致、混合活动列表和其他活动类型。
旧 v32 针对查询及通知的两项检查都应因缺少详情失败。
构建结果和完整验证写入 `analysis/jar-build/login48-v33-validation.json`。
修复版 454 项协议、网络和数据库回归全部通过，其中本次活动详情测试 11 项。
沿用既有范围配置排除自定义祈愿排期与默认假设不匹配的一项检查，
不运行依赖实际开服的 `GrasscutterTest`。

证据文件为 `activity-scene-v33-evidence.json`、`v33-client-loading-error.txt`、
`v33-client-ui-activity-native.asm`、`login48-v33-live-threads.txt`。

产物为 `grasscutter-login48-v33.jar`，由 `run-login48.cmd` 启动；保留 v32。
关闭旧服务端后启动新版并重新登录。应确认最后一格加载结束、可以进入场景，
并保留活动入口。客户端实际进场效果仍需游戏内复测。
