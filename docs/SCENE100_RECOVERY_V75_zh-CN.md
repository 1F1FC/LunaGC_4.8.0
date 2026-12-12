# v75：场景 100 的首批数据恢复

本次完成有原始数据依据的局部恢复，尚未补全希穆兰卡的整套场景实体和原版 Lua。

## 已恢复的内容

- 增加 8 个原始 4.8 场景数据文件：5 个路线文件，共 **90 条路线、464 个路点**；场景分区、布局和独立出生 NPC 配置各 1 个。
- 原有 `scene100_npcborn.json` 与固定 4.8 来源逐字节相同，包含 **10 个 NPC、7 个 group/suite 组合**。原加载逻辑要求相应服务端分组已加载，而本机缺少这些分组，导致客户端 NPC 显示调度被跳过。现在在关闭任务系统的沙盒模式中，通过客户端原有的 `GroupSuiteNotify` 下发这 7 组已经明确的套件信息。
- 增加 `src/main/resources/proto48/scene100-npc-recovery.lua`，记录原始 born ID、NPC ID、group ID、suite ID 的严格对应。此文件是本次编写的显示补偿规则，打包进入 JAR；它不是找回的原版区块或实体组脚本。位置和朝向仍读取原始资源，没有用 NPC 坐标代替其他机关或导航组坐标。
- NPC 补偿仅在场景 100、任务系统关闭、服务端没有对应 group 实例且 group Lua 文件不存在时生效。任务模式、已有组的套件状态、其他场景、未知 NPC 和不明确的套件列表均保留原来的加载要求。继续使用正常的距离筛选与已通知记录，不构造假的服务器实体或分组存档。
- 修复 `Route` / `RoutePoint` 的 JSON 字段兼容：同时接受 `name/points/pos` 和实际 4.8 导出的 `_name/_points/_pos`；省略的零值路线类型按 `OneWay=0` 读取。此前仅复制原始路线文件会丢失路点和位置，无法用于正确的平台路径同步。
- 补齐 `GroupSuiteNotify` 的实际 4.8 发包映射。原先该包的 opcode 是未解析占位值 1，协议桥会直接丢弃。真实消息是 `ECKDKCLFACN`，CMD **25964**，`map<uint32,uint32>` 位于字段 **10**。客户端接收器 `0x3f1e8c0` 在 `0x3f1e94c` 将每个 key/value 传给 NPC 管理器 `BPLFOOEPDDG.FLJLFPHIIOK`（`0x3a89ec0`），后者更新 group/suite 字典并刷新 NPC。证据见 `protocol/4.8/scene100-group-suite-evidence.json`；没有采用旧第三方资料中错误标为此消息的 CMD 1491。

独立出生 NPC 配置含 23 条记录，保留其中的任务及活动条件。补齐配置文件不等于服务端已经实现全部 23 个 NPC 的任务与对话调度。恢复路线也不会自动生成缺少定义的平台实体。

## 来源与复现

所有新增原始 JSON 固定取自 [DimbreathBot/AnimeGameData 的 4.8 提交](https://github.com/DimbreathBot/AnimeGameData/tree/411376ae92931a04d41ae5a9386d45c0d2deb8a8)。没有将本机 7.2 数据当作 4.8 数据使用。

下载、SHA256 校验和不覆盖现有文件的安装步骤封装为：

```powershell
python scripts/scene100/recover_resources.py --dry-run
python scripts/scene100/recover_resources.py
```

脚本先检查全部文件，再新增缺少的文件。已存在但哈希不同的文件会停止安装并明确报错。安装清单位于 `analysis/jar-build/scene100-resource-recovery.json`。原有主场景 Lua、dummy points、传送点、NPC 出生数据、运行配置和存档不修改。

本机资源目录被 Git 忽略，因此仅上传 JAR 或源码不能包含新增的 8 个 JSON；另一台服务器需要运行上述安装脚本，或同时部署新增数据文件。另提供仅包含这 8 个 JSON、来源清单和说明的 `scene100-resources-v75.zip`，校验后可解压到资源目录。本机已经安装，无需再次解压。

## 仍然缺少的原版内容

`scene100.lua` 引用的 `910001`–`910009`、`910099` 共 10 个区块 Lua 仍未找到，它们引用的完整实体组与玩法脚本也未恢复。现有 `Spawns.json` 与扁平场景 Lua 数据没有场景 100 的替代实体定义。

已检查本机资源副本、既有压缩包审计和多个公共资源来源；本轮新查询的目标路径没有取到对应文件，部分 GitHub API 请求返回限流，不能把限流当作“没有搜索结果”。查证文件保存在 `analysis/jar-build/scene100-source-audit/`。

因此 **普通怪物、采集物、宝箱、漂流挑战、赠礼箱及完整机关链尚未恢复**。没有生成空的原版区块文件来隐藏缺失日志，也没有根据一个 NPC 的位置猜测整组机关或宝箱的落点。继续恢复这些内容需要相应的原版 group 定义，或能核实 gadget/monster ID、config ID、坐标、suite 和触发器的等价数据。

## 测试与使用

`Scene100RecoveryV75Test` 通过真实场景 NPC 加载入口验证 10 条原始 NPC 记录、重复通知抑制、距离、任务模式与已有套件优先级；经过真实协议桥，用独立冻结的原生描述符验证 CMD 25964 和 group/suite map；用原始路线 JSON 检查全部路点坐标和发包序列化，另覆盖旧字段名兼容与默认路线类型。构建和 JAR 完整性结果见 `analysis/jar-build/login48-v75-validation.json`。

用保留的 v74 JAR 跑相同的 26 项定向测试，有 17 项失败；修复后全部通过。完整回归 **1352 项通过，0 失败、0 错误、0 跳过**。沿用两项既有排除：会启动真实服务的 `GrasscutterTest`，以及本地自定义祈愿表与默认夹具不一致的 `FeatureProtocolTest.defaultBannerTableLoadsAndAnswersTheWishEntry`；它们不计入上述数量。

构建日志：`analysis/jar-build/login48-v75-final-build.log`。JAR ZIP CRC、Java 17 字节码、编译输出一致性、预期差异范围、固定版本数据 SHA256 和资源补丁 ZIP 检查均通过。v74 的 Lua 上下文修复保持逐字节一致，原有协议规则只新增 `GroupSuiteNotify` 一项。

JAR SHA256：`6e3015d4d1adb6a4ca3545ee874a5a70f18dd4ee1f14b8c4506dfc321f09ba7e`

资源补丁 SHA256：`a1b1e29f2cab8a9936d1f001c2fa9c4e58191c785a6111878476006142173da3`

成品为 `grasscutter-login48-v75.jar`，兼容入口 `grasscutter.jar` 和启动配置同步更新。保留 v74 JAR，不自动重启现有服务；等待用户验证后再上传仓库。

在旧控制台输入 `stop`，再运行 `run-login48.cmd`，确认 `2.0.8-local-v75`。重新登录后进入场景 100，优先检查以下原始 NPC 所在位置：

| NPC | 位置 X / Y / Z | group / suite |
| --- | --- | --- |
| 21442 | -19.58844 / 359.43771 / 135.74789 | 610001020 / 1 |
| 21625、21626 | 约 95.5 / 411.8 / -898 至 -911 | 610003013 / 1 |
| 21641、21642、21643 | 约 1373–1376 / 201 / 788–800 | 610008022 / 1 |
| 21640 | 1432.14404 / 224.78630 / 792.33722 | 610008139 / 2 |
| 21644、21645、21646 | 约 1379–1384 / 201 / 791–797 | 610008158–610008160 / 2 |

客户端画面、NPC 对话与路线关联实体的实际效果需实测；这些测试不代表整个场景已完整可玩。
