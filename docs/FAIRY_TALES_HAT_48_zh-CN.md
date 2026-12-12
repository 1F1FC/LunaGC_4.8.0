# 飞帽匠戏法：UI 锁住与倒计时结束后卡住（v36）

产物 `grasscutter-login48-v36.jar`，继续使用 `run-login48.cmd`。

## 原因

v35 补齐了飞帽的关卡开放数据，但没有实现 4.8 的活动客户端玩法开始、结束消息。
飞帽游戏由客户端本地模拟，仍需要服务端确认开始、确认退出、接收成绩并返回结算对象。

客户端 `EOEMAGMPOOP.HLAPNLIPMPC`（0x5469a58）发起开始请求后设置等待标志
`+0x16c`，并在 0x5469b58 禁用 UI。收到开始回复后的
`BDMKDKIGGOI`（0x37bd12c）清除该标志并重新启用 UI。
旧版没有注册请求处理器，客户端始终收不到这个回复。

倒计时结束或主动退出时，`BEFKBMIOOIG.HIKNKLBKLPI`（0x568c2b4）发送结束请求。
`BEFKBMIOOIG.NPHFCNDIIEF`（0x5692df0）处理回复时要求字段 1186 的飞帽对象，
其中的完成标志决定是否打开成绩页。旧版既没有结束回复，也没有这个结算对象。

## 修复

- 为开始请求返回活动、玩法类型、关卡和返回码，恢复客户端的界面交互。
- 接收客户端上报的飞帽统计，返回成绩对象，区分正常结束与提前退出。
- 正常结束保存该关最高分及完成状态，主动退出不写成通关，不覆盖此前成绩。
- 重复结束请求返回相同回复，不重复写库；结束或退出后允许重新挑战。
- 三个关卡分别校验活动排期及开放状态；其他活动、玩法类型、错误关卡和无开始记录的
  结束请求均收到错误回复。活动换排期后不套用旧排期的记录。
- 在活动查询和活动更新中下发保存的最高分与完成状态，重登后继续保留。

| 消息 | 原生类型 | CMD | 关键字段 |
| --- | --- | --- | --- |
| ActivityStartClientPlayReq | DEAGCPLMEPH | 3703 | type=4, activity=11, level=14 |
| ActivityStartClientPlayRsp | AHNPEOAFCIK | 596 | activity=1, level=6, retcode=7, type=13 |
| ActivityEndClientPlayReq | OKOCHBOGLKB | 552 | cancel=4, activity=5, type=6, level=9, hat=1864 |
| ActivityEndClientPlayRsp | OMHKIJGOPFI | 5984 | cancel=3, level=6, type=8, activity=10, retcode=11, hat=1186 |

飞帽统计原生类型为 `BLABKEKPNGN`，分数为字段 12，完成标志为字段 7，
新纪录标志为字段 9。成绩由客户端本地玩法计算；服务端记录本局结果和个人最高分，
不额外发放奖励。其他活动玩法及入口不属于本次修改。

## 验证与复测

`FairyTalesHatProtocolTest` 使用独立原始客户端描述符，经实际请求路由检查三关开始、
结束、主动退出、重复包、重新挑战、较低成绩、零分、BSON 保存与恢复、
活动查询、排期隔离和重登后的会话状态。
另回归此前的协议、网络与数据库测试。

完整验证记录为 `analysis/jar-build/login48-v36-validation.json`；原生证据为
`analysis/jar-build/fairy-tales-hat-v36-evidence.json`。

关闭旧服务端，再运行原启动脚本并重新登录。
分别检查三关开始后按钮能够点击、正常倒计时结束显示成绩、提前退出能回到选择页面、
结束后能重新挑战，以及重新登录后最高分仍在。
自动测试验证了服务端行为，实际客户端 UI 效果仍需游戏内复测。
