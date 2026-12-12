# 4.8 武器与圣遗物更换修复（v14）

所有角色点击更换武器或圣遗物后没有效果，原因是运行时协议表缺少
`WearEquipReq`，原有装备处理器因此没有注册到客户端使用的 CMD 9416。
另外，已有更换应答和角色装备通知遗漏了 `equip_guid`，即使装备变更成功，
客户端也无法完整识别更换后的物品。

v14 仅补齐三个消息的运行时映射，沿用现有库存、更换、角色间互换、
属性重算和保存流程。

| 消息 | 4.8 原始类型 | CMD | 补齐字段 |
| --- | --- | --- | --- |
| WearEquipReq | JBNADPNKIKI | 9416 | avatar_guid=6、equip_guid=9 |
| WearEquipRsp | PFFJPLPDKDK | 8031 | equip_guid=5 |
| AvatarEquipChangeNotify | JJIILAMBLEF | 9523 | equip_guid=10 |

角色 GUID 与装备 GUID 均使用完整的 64 位编号。卸下圣遗物继续使用现有
`TakeoffEquipReq`（CMD 26696）和 `TakeoffEquipRsp`（CMD 28374）。

## 证据与验证

原始消息结构来自工作区已验证的 `analysis/proto48/raw.pb`，并与本地 4.8
ARM64 `dump.cs` 核对。`JBNADPNKIKI` 是唯一同时含 `HKLHPJBKFGK` 和
`IFDJOADODMH` 两个 uint64 字段的请求；两字段也出现在装备更换应答和通知中，
分别对应角色与装备。请求中的实例偏移为 0x20、0x28，字段号为 6、9。
CMD 9416 来自其覆盖函数 RVA 0x60D4108 的返回指令，未沿用旧协议字段号或 CMD。

`EquipmentProtocolTest` 使用独立截取的原始客户端描述符，经实际请求路由和
装备处理器执行库存操作。测试覆盖武器及五个圣遗物位置的更换、已装备物品在
两个角色间互换、五个圣遗物位置卸下，以及通知、应答、64 位编号和错误码。
测试通过内存中的物品替代数据库保存，不连接真实数据库或启动服务端。

Java 17 编译打包完成，18 项装备测试和此前 100 项回归测试全部通过，共 118 项。
JAR 全部压缩条目 CRC 检查通过；与 v13 相比仅 `proto48/runtime.json` 变化，
其中仅新增 `WearEquipReq` 并补齐另外两个消息的装备编号字段，所有服务端类
及其余协议规则保持一致。启动脚本已切换至 `grasscutter-login48-v14.jar`。

原始描述符快照：`src/test/resources/protocol48/equipment-4.8.pb`。
本机证据记录：`analysis/jar-build/equipment-4.8-evidence.json`。
本机构建校验：`analysis/jar-build/login48-v14-validation.json`。

## 使用

在旧服务端窗口输入 `stop` 正常关闭，再运行仓库根目录的 `run-login48.cmd`。
等待“加载完成”，完全退出并重启游戏后，更换一把背包中的同类型武器和一件
圣遗物，再试角色间互换、卸下圣遗物及退出重登后的装备保持情况。

客户端实测（2026-11-20）：用户确认武器、圣遗物更换、角色间互换、卸下圣遗物及重登保存均正常。
