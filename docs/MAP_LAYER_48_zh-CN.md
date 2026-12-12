# 4.8 分层地图修复（v12/v13）

## v13：希穆兰卡独立场景同步

v12 实测已恢复其他地图的分层显示；用户反馈希穆兰卡分层底图仍未显示。
进一步确认原发送代码仅为场景 3 设置分层快照，希穆兰卡属于独立场景 100，
其解锁数据必须作为场景 100 的子消息发送，主世界的同一份 ID 列表不能代替。

v13 将已有分层快照同步至 4.8 的三个分层世界：提瓦特（3）、旧日之海（11）、希穆兰卡（100）。
保持原有全配置 ID 列表的生成方式，客户端按场景使用相应数据。
协议字段及账号解锁进度不变。

本地资源证据：

- SceneExcelConfigData 中场景 100 的 scriptData 为 `Fairybook_LevelStreaming`。
- WorldAreaConfigData 将区域 700、701、702 关联至场景 100。
- MapLayerGroupExcelConfigData 的组 `10070101` 属于区域 701。
- 对应楼层 ID 为 `1007010101`、`1007010102`、`1007010103`；地图层列表亦有这三项。

新增测试解码实际发送的 CMD 3616，分别检查场景 3、11、100 的对应分层 ID，
并检查希穆兰卡三层楼层数据每次登录都会重新发送。
使用 `run-login48.cmd` 启动 v13，旧服务端先输入 `stop` 正常关闭；
等待“加载完成”后完全退出并重新登录游戏，切换希穆兰卡各层底图，再重登确认。
无需重新解锁。构建记录在本机 `analysis/jar-build/login48-v13-validation.json`。
Java 17 编译打包完成，100 项测试通过，其中分层地图测试 14 项。
JAR 压缩条目 CRC 检查通过；与 v12 相比仅世界场景信息发送类变化，
协议规则及其他服务端类均保持一致，启动脚本已切换至 v13。

## 原因

普通地图点亮由地图区域查询控制，地下分层由进场时的世界场景信息另外同步。
仓库已有 `PacketPlayerWorldSceneInfoListNotify`，会为主世界加入全部配置的地图层、楼层、
分层组，但 4.8 转换规则没有 `MapLayerInfo`，也没有父消息中的 `map_layer_info` 字段。
因此 v11 发送的场景信息只保留场景编号和标签，丢掉整个分层信息。

## 修复

仅补齐两种消息的运行时转换，沿用进场时已存在的发送流程和本地资源数据。

| 消息 | 4.8 原始类型 | 本次补齐的字段 |
| --- | --- | --- |
| PlayerWorldSceneInfo | JFEOKKIJCDE | map_layer_info=15 |
| MapLayerInfo | DLBFMIIAPGG | unlocked_map_layer_group_id_list=4、unlocked_map_layer_id_list=6、unlocked_map_layer_floor_id_list=14 |

外层 `PlayerWorldSceneInfoListNotify`（LOLFDMIDOIC，CMD 3616，info_list=14）保留原有规则。
本地资源有 238 个地图层 ID、171 个楼层 ID、105 个分层组 ID，均通过原来的主世界分层快照发送。
无需重新解锁或迁移账号存档。

## 字段证据

字段号及偏移来自工作区内已验证的 4.8 ARM64 客户端原始消息描述符和 `dump.cs`。

- `JFEOKKIJCDE.APGPFHDOHBE` 是 DLBFMIIAPGG，tag 15、实例偏移 0x30。
  `KDOCBHOOPDC.PNHBGKFGMBJ`（RVA 0x4415058）从 0x30 读取分层信息，
  用 0x38 处的场景编号调用分层管理器 `NMMFLDDMOGD.HJBIHFBBJIJ`（0x403B9B4）。
- 分层管理器按场景调用 `OOJMEHJHJBD.LBIMBJOIDNJ`（0x7BEF6BC），
  交给各分层组的 `EAKFNNEJJCI.LBIMBJOIDNJ`（0x69FCE08）。
- 分层组使用消息偏移 0x30（tag 4）判断组是否开放，
  使用偏移 0x28（tag 6）判断组内地图层是否开放。
  组内地图层对象 `NBAPHIKPJAO` 的 ID 位于 0x38，其配置类型 OJLNDMKBGFK
  含地图层 ID、所属楼层 ID和深度，对应 MapLayer 配置。
- 剩余偏移 0x20 的 ADIGAFMEEEI（tag 14）为楼层列表。
- 分析记录在本机 `analysis/jar-build/map-layer-*-native.txt`。

此前正常服记录中的 CMD 3616 不含分层子消息，未将其作为字段语义依据，
也未复制远端账号的解锁进度。

## 验证与使用

`MapLayerProtocolTest` 使用独立的原始客户端描述符和本地资源 ID 快照，
验证实际进场发送包中的三种完整列表、不同 ID 不互换、场景标签保留、
重复进场同步、空资源、packed/unpacked 编码和较大 ID。
测试不连接真实数据库或启动游戏服务器。

使用仓库根目录 `run-login48.cmd` 启动 v12；旧服务端需先输入 `stop` 正常关闭。
等待“加载完成”后完全退出并重启游戏，查看须弥或枫丹已开放的地下区域，
切换上下楼层，再退出重登检查。无需重新运行 `unlockall` 或地图解锁指令。

详细构建结果保存在本机 `analysis/jar-build/login48-v12-validation.json`。
Java 17 编译打包完成，10 项分层地图测试连同此前 86 项回归测试全部通过，共 96 项。
JAR 全部压缩条目 CRC 检查通过；与 v11 相比只有运行时协议表内容变化，
所有服务端类及其余协议规则保留，启动脚本已切换至 v12。
v12 客户端实测：用户确认其他地图分层显示正常，希穆兰卡底图未显示；由 v13 继续修复。
v13 客户端实测（2026-11-20）：用户确认希穆兰卡各层底图已正常显示，重登后仍正常。
