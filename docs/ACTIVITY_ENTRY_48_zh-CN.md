# 活动入口与基础列表修复（v29）

## 2026-11-21 外置配置替换后的加载修正

当前实际读取 `data/ActivityConfig.json`。从 `J:/GI/4.8/ActivityConfig.json`
替换后，启动日志报 `No time zone indicator`：六项活动的日期未附时区，
导致 Gson 无法解析，整份活动列表没有加载。这与活动按钮再次消失对应。

已为缺少时区的时间补齐 `+08:00`，根据本地 4.8 客户端活动类型枚举补齐
六项 `activityType=0`，并分配不同的非零排期编号，避免六项活动共用 schedule 0。
音乐活动 5072 的原结束时间仍保留，不重新开放已过期活动。
指定的源文件保持原样，修改的是服务端实际读取的外置配置，修改前已备份。

使用当前 v32 JAR 的 `JsonUtils`、`ActivityManager.loadActivityConfigData()` 和
实际活动资源独立加载验证：7 项全部成功加载，6 项当前开放，5072 已关闭；
4.8 排期通知 CMD 28447 包含全部 7 项排期。日志位于
`analysis/jar-build/activity-config-date-fix-validation.log`，字段修改清单位于
`analysis/jar-build/activity-config-date-fix.json`。
配置在启动时读取，需重启服务端并重新登录；无需更换 JAR。

## v29 修复记录

问题：主界面和派蒙菜单没有活动按钮。

## 已确认的缺口

- `OPEN_STATE_ACTIVITY_ENTRY_OPEN` 为 1403，资源要求完成任务 35311。
  当前 `config.json` 的 `questing.enabled=false`，该任务不会正常解锁入口。
- `GetActivityInfoReq` 和 `GetActivityScheduleReq` 没有运行时映射，处理器不会注册。
  虽然登录时发送了排期，客户端后续查询不能完成。
- `ActivityInfo` 丢失活动类型、满足条件列表和首日时间；活动类型为零会影响客户端
  选择活动组件。`ActivityWatcherInfo` 丢失目标编号和总进度，音乐记录丢失最高分。
- 排期通知原来无论时间均发送 `is_open=true`。本地多项附加活动已过期，
  其中部分 ID 不存在于资源中。默认内置音乐活动排期也已在 2023 年到期。

## 修复

在关闭任务系统时，登录自动解锁状态 1403，已有账号也能生效。
启用任务系统时继续检查原任务条件。已解锁状态按整数 ID 查询，避免重复处理。

补齐活动查询、排期查询处理器，以及基础活动字段的 4.8 映射；配置里的
`meetCondList` 与实际满足的条件去重合并。客户端请求不存在的活动时仍返回
有效回复，其余有效活动正常返回，避免整次查询因空指针没有回复。

登录通知和主动查询共享排期生成逻辑，按 `openTime/closeTime` 判断开放状态。
内置默认音乐活动 5072 的结束时间延长到 2099 年。当前外置活动配置保留，
已有音乐活动仍在有效期内，过期活动会按关闭状态发送。

| 消息／字段 | 原始 4.8 类型 | CMD／tag |
| --- | --- | --- |
| GetActivityInfoReq | CAKPJOLBPPN | CMD 23697，activity_id_list=14 |
| GetActivityScheduleReq | AAMJNLIJKGJ | CMD 2749，空请求 |
| GetActivityInfoRsp | PDNIDNPLGAO | CMD 3006，activity_info_list=1 |
| GetActivityScheduleRsp | EOPAOKAIDEO | CMD 23827，activity_schedule_list=15 |
| ActivityScheduleInfoNotify | GOIBOFCAPBN | CMD 28447，activity_schedule_list=10 |
| ActivityInfo | PPEILGPDKBG | activity_type=1，meet_cond_list=14，first_day_start_time=1157 |
| ActivityWatcherInfo | KNBHEOPOIBL | watcher_id=4，total_progress=5 |
| MusicGameRecord | MDPMEMCPMOB | max_score=4 |

字段和请求依据本地 4.8 客户端的实际构造／消费路径确认，不按跨版本相同 tag 推测。
排期处理 `0x37b6308` 会调用 `0x37b0d6c`，通过元数据 `0xe6793f8` 发送
CAKPJOLBPPN。排期主动查询发送点为 `0x5476354`，元数据为 `0xe677f28`。
详情处理 `0x5476db0` 读取 `ActivityInfo+0x90` 的类型并选择组件；
`+0x28` 的条件在 `0x3797fc4` 加入满足条件集合；`0x379d3e8` 使用 `+0x98`
计算活动天数。具体证据保存在 `analysis/jar-build/activity-entry-v29-evidence.json`
及 `v29-activity-*.asm`。

## 验证与使用

`ActivityEntryProtocolTest` 使用独立原始描述符，覆盖关闭／启用任务系统、
既有账号状态、活动详情请求路由、排期查询、过期／未开始／提前关闭、
条件合并、未知活动 ID、目标进度与音乐分数同步。完整回归结果记录在
`analysis/jar-build/login48-v29-validation.json`。
旧 v28 的三项针对性检查中，两项分别复现了入口未解锁和详情请求映射缺失；
修复版完整协议、网络和数据库回归 389 项全部通过，其中活动入口 13 项。
沿用既有测试范围配置，排除依赖默认祈愿排期 803/893 的一项测试，
当前工作区使用自定义排期 6666；未执行依赖实际开服的 `GrasscutterTest`。

产物为 `grasscutter-login48-v29.jar`，启动脚本仍是 `run-login48.cmd`。
关闭旧服后启动并重新登录，确认主界面及派蒙菜单出现活动入口、点击后能打开列表。
协议测试不能替代客户端 UI 实测；各具体活动玩法仍取决于现有资源和玩法实现。
