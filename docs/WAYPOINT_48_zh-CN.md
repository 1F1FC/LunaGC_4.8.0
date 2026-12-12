# 4.8 地图锚点传送修复（v8）

点击地图上的“传送”后，地图关闭但人物不移动：客户端发送了请求，
但 v7 的协议表没有 `SceneTransToPointReq`，注册处理器时直接跳过了它。
v8 补齐该请求及地图锚点列表的转换，继续使用原有的落点资源和传送逻辑。

## 已核实的协议

| 消息 | 4.8 原始类型 | CMDID | 4.8 字段 |
| --- | --- | --- | --- |
| SceneTransToPointReq | NOFGEMKOEAL | 26871 | scene_id=7，point_id=15 |
| SceneTransToPointRsp | GFLGFGNNFKI | 27181 | scene_id=12，point_id=14，retcode=13（已有） |
| GetScenePointReq | CBBBBAHFDBE | 28165 | 补 belong_uid=10 |
| GetScenePointRsp | OBCEMDEACJO | 8529 | 补 unlocked_point_list=4，unlock_area_list=9，unhide_point_list=1，belong_uid=7 |
| ScenePointUnlockNotify | BMKBJCPMPCF | 原有映射 | 补 unhide_point_list=11 |

证据来源：

- 本地点击锚点时出现 CMD 26871；场景 3、锚点 6 的请求正文为 `38 03 78 06`。
  原生类型 `NOFGEMKOEAL` 的场景字段 `JKHKNCCPJDL` 位于偏移 0x1C、tag 7，
  锚点字段 `MPCMELIIENL` 位于偏移 0x20、tag 15；CMD 方法位于 RVA 0x4ACA2AC。
  旧 Java 请求使用 point_id=11、scene_id=13，不能直接解析原始请求。
- 场景 3、锚点 6 的服务端资源含有效 `tranPos`，约为 `(2682.84, 197.61, -1642.16)`。
  修复使用资源读取目的地，不在代码中固定锚点或坐标。
- 用户已有的正常服响应中，CMD 8529 的 tag 4 包含场景 3 的锚点编号，tag 9 包含区域编号。
  原生地图处理器 RVA 0x442C25C 从偏移 0x50（tag 4）读取解锁状态并更新地图。
- 同一原生处理器对偏移 0x60（DPEGEEMHNAI，tag 1）的列表调用
  `MEDOPNLLABM(scene, point, false)`，恢复锚点显示；对应的隐藏列表传入 true。
  `ScenePointUnlockNotify` 使用同一个字段名 DPEGEEMHNAI（tag 11）和同一处理路径。
  因此恢复其 `unhide_point_list` 用途，不按旧字段号猜测。

仅增加有依据的转换；未识别的其他地图字段仍不发送。未复制正常服玩家数据。

## 验证与复测

`WaypointProtocolTest` 使用单独提取的原始 4.8 描述符，检查实际点击请求、
多个场景和锚点、成功和失败响应、解锁与显示列表、packed/unpacked 列表、
所属玩家编号，以及两轮完整的场景握手。构建产物为 `grasscutter-login48-v8.jar`。
新增 10 项测试连同原有 47 项测试全部通过。最终 JAR 的独立检查也能读取本地海滩
点击记录，正确还原场景和锚点，并生成客户端布局的传送及地图响应。
产物 CRC 和必要依赖检查通过，校验记录在 `analysis/jar-build/login48-v8-validation.json`。

本地 v8 运行日志已记录场景 3 的锚点 48、7、50，以及跨场景到场景 100 的锚点 15；
每次均完成 READY、INIT、DONE。最近两次传送的成功响应和通知坐标也已核对，
坐标与本地落点资源一致。用户已实测确认：重启 v8 后，两次锚点传送均成功到达。

在旧服务端输入 `stop` 正常关闭，再运行 `run-login48.cmd`。
客户端重新登录后，先传送到坠星山谷海滩，再连续传送到另一处锚点。
日志中的 `[Waypoint]` 表示请求进入处理器；后续应出现新一轮 READY、INIT、DONE。
上述连续两次传送复测已通过。
