# v46 雀雀球明文进度

任务范围来自父代理明文确认：用户实测 v45 匹配正常、雀雀球可正常弹出结算；不改这两条成功路径。仅修 12 分仍显示未达成目标的结算字段、以及仍为 0 的币获取上限。禁止本代理打包或重启。

## 已更正的币上限语义

此前把雀雀球详情 tag12 当作币上限是错误的。本轮核对完整客户端消费链后确认：

- `EOEMAGMPOOP` 活动条目的 `ActivityInfo` tag2042（`BFIPEMLADGM`，对象 +0xb0）由 `KKEOIHDPEGM.EMCEOPMAENJ`（0x67f01ec）读取。
- `ActivityInfo` tag138（`GDDJPHLOGLL`，对象 +0x78）由 `NFPJKOCOIKN`（0x67eefc4）读取，是实际已获币计数。
- `FAMLHEFFMDF`（0x67effd0）把这两个值传给格式化文字。单人、多人和活动首页均调用它；这才是“当前可获取”文字消费链。
- `NJDPOHOGCDM` 详情 tag12（+0x30）在 MP 页 0x79c07f8 被读出，随后写入 `MonoBirdBallLevelSelectionSubPageMpMode._totalWinCount`（+0x38），是多人总胜场。不是币上限。

已修改 `BirdBallDetails48`：仅在 activity5200/type4801 的 ActivityInfo tag2042 写 uint32 最大值 4,294,967,295；撤销 detail12 的伪造最大值；不修改 tag138，不写玩家钱包或数据库。已存在的 detail725 内容也会保留。

## 已修正的结算目标字段

4.8 结果 `BFEMBNJICDB` 的原生消费链 `CMGBEJLGNPC.HHMFJEPBMMM`（0x41fe334）把 tag13 取反为结算上下文第一个布尔值；`AIFBNNFEEIN`（0x3713f9c、0x3712c8c）用它选择成功布局。当前服务端未写 tag13，默认 false 的取反本来就是成功布局，所以不是简单的「成功 bool 写错」。本轮不随意设置 tag13/14/15。

实际缺少的是结果 tag3（`KGFCNHFNOGJ`，`COOCKAIACIA` 列表）及活动单人关卡详情 tag14（`GICDGCIOIIC`，累计完成的 Exhibition ID）。客户端把结果 tag3 转为 `(目标描述,true,显示数)`，再调用 `KKEOIHDPEGM.GDJEEFBIPCN`（0x67f2120），按详情 tag14 判断其余目标是否还需要显示为未达成。旧服务端仅回显 score 和统计，从未写这两组目标字段。

### 真实目标配置

`ActivityBirdBallSingleLevelExcelConfigData.json` 的三档阈值字段依次是 `AEGBEABJFPD`、`ECOGICOMNFL`、`CMFJEGMAPNL`。每个 level 通过 `seriesId` 对应 `ExhibitionScoreExcelConfigData.json` 的同系列三条目标；显示数依次为 100/100/50。八关数据已写入 jar 内 `proto48/bird-ball-levels.json`，不依赖运行机器上的额外文件。

| 关卡 | 目标指标 | 低/中/高阈值 | Exhibition ID |
|---|---|---|---|
| 1 | 击出数 | 2/3/5 | 282/283/284 |
| 2 | 得分 | 8/10/14 | 270/271/272 |
| 3 | 击出数 | 1/2/3 | 285/286/287 |
| 4 | 得分 | 6/8/12 | 273/274/275 |
| 5 | 击出数 | 1/2/3 | 288/289/290 |
| 6 | 得分 | 12/14/18 | 276/277/278 |
| 7 | 击出数 | 2/3/5 | 291/292/293 |
| 8 | 得分 | 16/20/24 | 279/280/281 |

因此「12 分拿满三档」对应第 4 关，12 分应返回 273、274、275 三个达成目标；第 2、6、8 关的满档分数不同，不能统一按 12 分。

结束请求 `NCOMNOBBLBH` 的 tag13 为得分，tag8 为击出统计。原生 `CMGBEJLGNPC.KBNCBKCJGND`（0x41fd318）在 Kickout 模式下用初始对方球数减剩余对方球数生成 tag8；这些关卡按 tag8 判断目标，其他关卡按 tag13。

### 服务端改动和边界

- `PlayerActivityData` 按活动排期保留 raw bestScore、最佳击出统计、累计已达成目标 ID；一次正常结束至多保存一次；取消不保存。没有修改真实数据库。
- 结果 tag3 只返回本次新达成的目标，每个目标包含真实 Exhibition ID 和配置显示数；重复相同结束沿用已有幂等回复，重新开局不再次报告旧目标为新目标。
- 单人详情 tag14 回传累计目标，重进及 BSON 还原后保持；排期变化隔离。
- 最佳击出统计先只保存，不把未确认语义的单人详情 tag9 猜写为击出数。原有 raw bestScore 仍放 tag3。
- 未改已实测成功的开始、匹配、结束响应路由及状态清理流程。
- 正常非取消完成后先发布含新目标的 ActivityInfo，仍保留 type7/level 的 currentPlay；随后沿用 EndRsp→清状态通知。原生 EndRsp 消费时立即读本地详情，若先回结果再同步，可能将新达成目标又追加成未完成项。新增包顺序断言覆盖该条件；取消没有额外前置同步。
- v45 旧记录只有 raw score，不能从其原始分数伪造历史击出数或历史目标；正常新通关后按本轮统计保存。

**奖励边界：当前 Bird Ball 结束逻辑原本没有物品库存发币事务。本轮结果目标条目中的 100/100/50 是客户端原配置的展示数，未凭空写钱包/雀雀币余额、未修改 ActivityInfo138。目标持久化表示已达成，不构成真实发币验证；后续若补发币，应使用真实活动奖励事务，不能直接设任意余额。**

### 重复全完成关卡的原生显示边界

`HHMFJEPBMMM` 在 0x41feb58 跳过详情 tag14 已完成项，只把结果 tag3 新达成项加入 true 目标列表。全部目标此前已完成且本次 tag3 为空时，最终目标列表为空；`BEACJODADAJ` 在 0x37121dc→0x3712264 明确走空列表说明，读取 e7ba4d0 对应的本地化 key。这与用户此前描述的「未达成目标」位置相符，但尚未解码该 key 的中文文字，不能断言精确文案。本轮不会为了填满结算列表重复报告旧目标为新奖励；活动选关页仍根据 tag14 显示真实历史完成状态。空列表与总体挑战成功布局是独立状态。

原生证据：`analysis/jar-build/v46-bird-target-result-native.asm`、`analysis/jar-build/v46-bird-result-ui-consumer.asm`、`analysis/jar-build/v46-bird-reward-goals-ui.asm`、`analysis/jar-build/v46-bird-challenge-goal-consumer.asm`、`analysis/jar-build/v46-bird-goal-details-consumer.asm`。

新增定向测试覆盖 12 分三目标、差 1 分、Kickout 指标、重复目标、取消、BSON 重登、八关阈值、cap2042、保留138/真实多人胜场、其他活动不受影响。按父代理要求未运行 Gradle、未编译打包；由父代理统一执行。真实客户端结算目标排版、重复通关显示和币上限文字仍需游戏复测，不能把协议断言当 UI 验证。

本轮尚未编译或打包。
