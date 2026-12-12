# 传说任务、导能原盘入口与剧演准备间（v40）

产物：`grasscutter-login48-v40.jar`。`run-login48.cmd` 已指向该版本。
本次没有自动重启正在运行的服务端。

## 传说任务界面

4.8 客户端打开传说任务使用 `LKNFHLNNEPP`（CMD 774），原版本缺少请求映射。
解锁请求 `LMILLBCPOHO`（CMD 29582）也未注册，因此原有处理器无法执行。

v40 补齐请求与列表响应映射。列表使用实际 `PersonalLineExcelConfigData`、
章节等级要求及玩家存档，区分可解锁、锁定、进行中和已完成的传说任务。
仅创建过但仍为 UNSTARTED 的子任务不会导致任务从界面消失。
章节是否完成以章节的最后一个任务为准，避免把完成开场任务误判为完成整章。
打开界面不会自动开始任务、消耗钥匙或修改任务完成状态。

解锁时检查等级、前置任务、钥匙和重复解锁，成功后扣除一把钥匙并保存。
当服务器关闭任务系统时，沿用沙盒行为跳过前置任务限制，保留等级和钥匙限制。

| 消息 | CMD | 原生字段 |
| --- | ---: | --- |
| PersonalLineAllDataReq | 774 | 空消息 |
| PersonalLineAllDataRsp | 27462 | 进行中=1、锁定=2、钥匙=8、每日进度=10、完成=11、可解锁=14 |
| UnlockPersonalLineReq | 29582 | personal_line_id=11 |
| UnlockPersonalLineRsp | 27701 | personal_line_id=2、retcode=7、chapter_id=9 |

原生证据：`HPHOEIIMFPE.PCMGIPJCNOK`（0x5e5e3fc）发送列表请求，
`GLFBMPCPPOH`（0x5e66224）读取响应中各列表，
`FELEDBOPDHP`（0x5e6ff14）发送解锁请求。

## 导能原盘·引理

该活动为 activity 5202、type 4803，与其他版本的增益类活动不同。
原有 ActivityInfo 缺少客户端要求的 `recharge_disk_detail_info`（原生字段 2025），
同时服务器场景点表未包含活动入口 1344，默认地图解锁列表也不包含此入口。

v40 补充六个关卡的初始记录，按照活动开始时间和各关开放日设置开放状态。
沙盒模式下，活动开放时在场景 3 的地图响应中显示并解锁客户端已知的入口 1344。
不填造分数、完成状态、最佳记录或奖励领取状态。

关卡来自本地 4.8 `RechargeDiskLevelExcelConfigData`：level 1–6 对应 dungeon 9121–9126；
入口来自 `RechargeDiskOverallExcelConfigData` 和现有 `DungeonEntryExcelConfigData`。
原生细节对象为 `HEJHPFKFOGD`，字段 6 为 `KJAGFIPOCHH` 关卡列表。

**范围限制：这部分修复了关卡详情和地图入口显示，未实现完整的编队、挑战和结算流程。**
现有服务器资源还缺少入口 1344 的实际场景点和传送坐标；本次没有编造落点。
地图上显示入口后，若继续点击入口传送或进入挑战，仍可能遇到后续缺口。

## 剧演准备间

地图的准备间传送不是普通锚点请求。
客户端 `ICIGHCALBML.HOACJCFNDLN` 在 0x5e9c548 开始识别剧演入口，
在 0x5e9c5b8 调用 `FKKBHAFMOHN.LBDOMJEKHKK`（0x786808c），
发送空请求 `PAIANGNIKJJ`（CMD 6994）。

v40 注册独立处理器，通过现有 `World.transferPlayerToScene` 进入 dungeon 156、scene 48000，
发送进场通知与新的场景令牌，设置普通副本管理器和返回场景信息。
出生点与朝向读取 `resources/Scripts/Scene/48000/scene48000.lua`。
从西风骑士团内部进入时保留室内入口点 2，其他情况使用外部入口点 1218。
已经处于准备间时重复请求不会重载场景。
该修复仅处理准备间传送，不表示剧演战斗模式、选角、祝福或奖励流程已经实现。

## 验证与使用

600 项回归测试通过，其中新增 22 项。测试覆盖：

- 使用独立冻结的原生描述符构造请求，经真实消息路由验证传说任务响应与解锁。
- 读取实际章节、任务资源，验证等级、前置条件、完成状态、钥匙和重复请求。
- 导能原盘第 1、3、6 天开放记录、过期活动、地图入口及原生序列化。
- 准备间请求经过真实 World 传送代码，验证出生点、朝向、进场令牌、返回场景和重复请求。
- 缺失场景、缺失出生点或传送被拒绝时不启动错误的场景切换。

场景实体、Lua 加载和数据库写入在测试中隔离，没有操作真实玩家数据库。
JAR CRC、Java 17 版本命令加载、与 v39 的产物差异和旧 JAR SHA256 均已校验。
校验报告：`analysis/jar-build/login48-v40-validation.json`。

关闭旧服务端，运行 `run-login48.cmd`，重新登录后复测三个入口。
游戏内实际加载仍待客户端确认；准备间成功进入时服务端日志包含 `[RoleCombat]`。
