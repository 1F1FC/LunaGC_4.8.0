# 飞帽达标后无法领奖（v37）

产物：`grasscutter-login48-v37.jar`。启动脚本继续为 `run-login48.cmd`。

## 原因

v36 保存了飞帽关卡最高分，但没有完成相应的活动目标（watcher），
客户端领奖页仍把这些目标视为未达标。4.8 使用的批量领奖消息已有协议映射，
但没有服务端处理器，实际领取链路也不完整。

## 修复

结算时按 `NewActivityWatcherConfigData.json` 中的真实条件同步目标进度，
活动查询时也会根据已保存的最高分补齐进度。因此 v36 已打出的成绩不需要重刷。
同一排期内，已有领取标志不被覆盖；其他关卡和其他活动目标不被自动完成。

| 关卡 | 第一档 | 第二档 | 第三档 |
| --- | ---: | ---: | ---: |
| 1 | 500 | 1000 | 2000 |
| 2 | 800 | 1600 | 2400 |
| 3 | 2000 | 3000 | 4000 |

补齐批量领取处理：检查活动有效期、目标归属、达标状态及领取记录，
按 `RewardExcelConfigData.json` 发放物品、保存领取状态并同步活动页面。
同一请求中的重复目标去重，重复领取不会再次发奖；混合无效目标的请求不部分扣除领取资格。
背包空间或堆叠容量不足、奖励资源缺失时返回错误，不消耗该次领取。

奖励中的星游币（物品 176）是活动货币，原通用虚拟物品分支没有处理它。
现在余额保存到活动数据，并通过 `ActivityCoinInfoNotify` 与活动详情同步。
原石、摩拉及材料使用既有背包系统发放。玩家和活动数据均会保存。

消息依据本地相同版本原始描述符及原生发送点核对：

| 消息 | 原生类型 | CMD | 关键字段 |
| --- | --- | --- | --- |
| ActivityTakeWatcherRewardBatchReq | GHECLEJDLEA | 9829 | watcher_id_list=2, activity_id=7 |
| ActivityTakeWatcherRewardBatchRsp | FAMILEAPHJB | 7118 | retcode=4, watcher_id_list=8, activity_id=9, item_list=15 |
| ActivityCoinInfoNotify | IDKGJLBDMNO | 2107 | activity_coin_map=2, schedule_id=6, activity_id=8 |

客户端发送方法为 `EOEMAGMPOOP.KDEFHOOMJBN`（0x37b1010）。
具体证据保存于 `analysis/jar-build/fairy-tales-hat-rewards-v37-evidence.json`。

## 验证与使用

测试使用本地实际目标、奖励和材料配置，检查九档条件的临界分数、旧成绩恢复、
单档及全部领取、背包与活动货币实际入账、重复请求、BSON 保存恢复、
已领状态保留、换排期、资源缺失和背包已满。
最终回归和 JAR 校验记录见 `analysis/jar-build/login48-v37-validation.json`。

关闭旧服务端后，运行原脚本启动 v37 并重新登录，打开飞帽领奖页即可按已有最高分领取。
实际客户端的领取效果仍需游戏内复测。
