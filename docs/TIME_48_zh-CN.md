# 时间调整与 time 指令（v30）

问题：在派蒙时间界面调整后，时间不变，或跳到 00:00。

4.8 的时间界面使用 `SkipPlayerGameTimeReq`，当前运行时没有该请求的映射，
因此处理器没有注册。虽然 `SkipPlayerGameTimeRsp` 已有映射，但遗漏了
`game_time`，客户端把成功回复中的目标时间读为默认值 0。

本次沿客户端确认按钮的实际发送路径核实，并补齐以下映射：

| 消息 | 原始类型 | CMD | 字段 |
| --- | --- | --- | --- |
| SkipPlayerGameTimeReq | BOACEAHNNHE | 28321 | game_time=6，client_game_time=7，is_force_set=15 |
| SkipPlayerGameTimeRsp | EGHCALAEINJ | 21111 | game_time=11，client_game_time=14，retcode=1 |

确认按钮 `AKEBLBILBGF.HBFPOCKBGED`（0x3431144）调用
`PCBGKACPOHP.BICCGCMHHCK`（0x3b9a300）。发送函数把目标时间、客户端原时间
写入请求的 0x20、0x1c，发送元数据为 0xe6f45e8。
回复处理函数 0x3b9a4b4 在 0x3b9a5f0 读取 0x28、0x2c 的两个时间，
用前者转换成目标钟点，并计算跨日差。证据保存在
`analysis/jar-build/time-v30-evidence.json` 和 `v30-time-*.asm`。
请求新增的第三个整数参数（tag 13）没有旧业务字段对应，保持未映射。

调时后的时间立即同步到世界玩家，同时保存发起者的游戏时间。
读取协议的 uint32 时按无符号分钟数转换，避免较大累计天数变成负数。
直接设定世界时间时重置时钟计时基准，避免把旧的更新间隔再次加到新时间上。
正常周期保存同一时间值时继续保留原计时基准。

## time 指令

游戏内使用：

```text
/time                  查询当前世界时间
/time get              同上
/time set 12:30        调到下一次 12:30
/time 06:15            调到下一次 06:15
/time set 720          调到下一次 12:00（数字按分钟，范围 0–1439）
/time add 60           增加 60 个游戏分钟
```

控制台指定在线玩家，例如：

```text
time @10001 set 18:00
time @10001 add 90
```

游戏一天是 1440 分钟。设定钟点会保持累计天数向前推进；例如从 23:00 调到
06:00 会到次日 06:00，不会把累计天数清零。`add` 接受非负整数分钟数，
可以跨越多日；24:00、12:60、负数和不完整参数会拒绝执行。
任务锁定世界时间时会给出失败提示，不会报告调整成功。

沿用指令框架的在线目标选择和权限检查，权限为 `player.time` 和
`player.time.others`。`help time` 可查看用法。

## 验证与启动

`TimeProtocolTest` 使用从原始客户端描述符单独提取的 fixture，
检查调时请求路由、目标与客户端原时间不混淆、00:00、23:59、跨日、
uint32 边界、持久化、即时同步、计时基准和指令扫描／参数处理。
完整结果记录在 `analysis/jar-build/login48-v30-validation.json`。
旧 v29 的 7 项针对性检查全部复现缺失映射或回复时间为 0；
修复版 418 项协议、网络和数据库回归全部通过，其中时间测试 29 项。
沿用既有范围配置排除依赖默认祈愿表的一项检查（当前使用自定义排期 6666），
未执行依赖实际开服的 `GrasscutterTest`。

产物为 `grasscutter-login48-v30.jar`，启动脚本为 `run-login48.cmd`。
关闭旧服后启动并重新登录，在时间界面分别测试 06:15、12:30、23:59、
00:00 和跨日，再测试 `/time set 18:45`。协议与指令测试不能替代游戏 UI 实测。
保留 v29 JAR，修改前源码和映射备份在 `analysis/jar-build/login48-v30-baseline/`。

打包核验发现，工作区默认活动配置的音乐活动结束日期与已交付 v29 不同。
为使时间修复包延续 v29 的活动配置，使用 `v30-package-resources.gradle`
打包已交付的默认配置，不改动工作区这处源码文件；当前外置活动配置也保持原样。
