# v45 雀雀球与匹配核查

> v46 更正：本文关于「详情字段 12 是币上限」的结论错误。字段 12 实为多人总胜场；真正上限是 ActivityInfo tag2042。以下保留为历史排查记录，最新结论与实现见 `BIRD_V46_PROGRESS.md`。用户已在 v46 排查时确认 v45 匹配正常、雀雀球可正常弹结算；本轮只修目标达成显示与币上限。

## 已确认并修改的错误

### 「当前可获取」雀雀币上限

4.8 客户端的雀雀球详情 `NJDPOHOGCDM` 使用字段 12（对象偏移 `+0x30`）显示当前可获取的币上限。v44 把 `ActivityInfo` 字段 138 写成最大值，实际改的是「已获得币」计数；客户端会用它与活动总上限比较，因而可能误判为已达上限。

v45 撤掉字段 138 的最大值写入，仅把雀雀球详情字段 12 写为 uint32 最大值 **4,294,967,295**。这项修正有本地 4.8 原生读取代码和协议解析验证；最终游戏显示仍由用户复测。

证据：`analysis/jar-build/v45-bird-cap-active-interaction.asm`，`BirdBallDetails48.java`。

### 当前客户端玩法状态的推送加固

雀雀球客户端在发送结束请求前，读取 `ActivityInfo` 字段 480 的当前玩法状态；其子字段 15 必须为雀雀球类型 7。原生入口 `CMGBEJLGNPC.KBNCBKCJGND`（`0x41fd318`）的检查失败会直接返回，无法提交结束请求。

v45 从当前 `ActivityClientPlayManager` 会话显式生成并推送该状态，避免只依赖持久化数据中的 transient `PlayerActivityData.player` 反向引用。开始成功前推送 type 7 和 level，结束成功后推送空状态。

这修正了可复现的「反向引用缺失会漏推当前玩法」问题，**尚未证明就是用户通关后 UI 消失的根因**。通常登录加载会设置该反向引用，因此不能仅凭这项加固宣称游戏结算已修好。

已只读核查原生开始响应调用链：`EOEMAGMPOOP.BDMKDKIGGOI`（`0x37bd12c`）、`DFFPPIEDMFE.BDMKDKIGGOI`（`0x6558998`）及雀雀球 `EKLACKGDHAA`（`0x41fd0a4`）。这些函数未发现清空或替换 `ActivityInfo.current_client_play` 的操作；未发现先发状态被开始响应覆盖的证据。

证据：`analysis/jar-build/v45-start-response-currentplay-audit.asm`，`analysis/jar-build/v45-bird-result-processing-full.asm`。

## 仍待真实客户端复测的结算与匹配

本轮没有操作用户的游戏客户端。协议测试成功、原生代码分析和新增日志均不能替代游戏实测。

- 雀雀球达成目标后结算界面、UI 恢复和盘子收起，仍待用户复测。
- 副本匹配及雀雀球伙伴共乐按钮，仍待用户复测。已有服务端同服队列、组队确认和副本进入流程；尚未实现或验证完整雀雀球多人投球轮次与结算引擎，不能称作完整多人玩法已完成。
- UID 3333 数据库中的 `PROP_IS_MP_MODE_AVAILABLE`（10018）和 `OPEN_STATE_MULTIPLAYER`（49）均为 1，不能把该账号的问题归因于联机未开放。

### 更正此前「没有发请求」的推断

`payload_dump` 仅在启动参数 `grasscutter.debug.payloadDump=true` 时生成，默认关闭；文件名前缀没有匹配文件，不能证明实际游戏没有发送请求。此前仅凭没有 `[Match]` 成功入队日志也无法排除服务端已收到但拒绝请求，因为失败分支原来没有 INFO 日志。

v45 增加窄日志，供真实复测区分请求入口、拒绝原因与成功响应：

- `[Match] ... received start ...`：匹配类型、目标、场景、加载状态、世界人数和在线状态。
- `[Match] ... rejected start ...`：是否符合入队条件、目标是否有效、是否已有待确认队伍。
- `[Match] ... start response ... retcode ...`：开始匹配响应结果。
- `[ClientPlay] ... published activity ... current type ... level ...`：会话发布的活动状态。
- `[BirdWire] ...`：父代理补充的最终原生出站活动状态、详情字段 12 与计数字段 138。

原生匹配 sender `DJAGHBGLKKA.NFBJEHCCKOE`（`0x80589e8`）直接构造 `PlayerStartMatchReq`（20874）。已检查基类异步检查链、已有队列提示和雀雀球匹配启动回调，尚未找到可确认为用户无响应根因的前置阻断。未擅自给未知空请求分配 opcode。

## 已运行的定向验证

`BirdBallProtocolTest` **28 项通过**，包括关卡开始与结束响应、结果持久化、币上限 uint32 原生解析、缺失 transient 反向引用时仍发布完成门槛。该结果只说明这些测试覆盖的服务端与协议行为符合预期。

测试日志：`analysis/jar-build/login48-v45-bird-tests.log`（`BUILD SUCCESSFUL`）。增加匹配日志后的最终编译和统一测试由父代理执行。
