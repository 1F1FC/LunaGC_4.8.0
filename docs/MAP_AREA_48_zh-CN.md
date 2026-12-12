# 4.8 地图底图全黑修复（v10）

## 原因

锚点显示与传送通过 `GetScenePointReq/Rsp` 工作，地图底图的点亮区域由
`GetSceneAreaReq/Rsp` 单独同步。v9 的运行时协议表缺少 `GetSceneAreaReq`，
导致已有处理器未注册；同时缺少 `SceneAreaUnlockNotify`，实时区域通知被丢弃。
因此即使账号已通过 `setProp unlockmap` 保存全图区域，也会只显示锚点，底图全黑。

本地已有 973 条 CMD 26405 查询记录，标记为 UNKNOWN，包括多个场景。
运行日志也确认本账号此前执行过 UnlockMap。无需清除账号进度或重新创建账号。

## 修复与证据

| 消息 | 原始类型 | 4.8 CMDID | 4.8 字段 |
| --- | --- | --- | --- |
| GetSceneAreaReq | MOJKNBDAIGL | 26405 | belong_uid=8，scene_id=13 |
| GetSceneAreaRsp | ANAGEOCEAFP | 22550 | area_id_list=3，scene_id=7，retcode=10，city_info_list=12（原有规则） |
| SceneAreaUnlockNotify | MKILCJAFFNE | 29794 | area_list=4，scene_id=5 |

补齐请求及通知的转换，沿用原有查询处理器和账号 `unlockedSceneAreas` 数据。
不扩大已解锁区域、不修改账号存档，不改动 v8 的传送或 v9 的功能解锁逻辑。

证据来自已有正常服会话和本地 4.8 ARM64 客户端：

- 正常服查询 CMD 26405 的正文 `40 92 4e 68 06` 和 `40 92 4e 68 64`，
  分别查询场景 6 和 100，tag 8 为世界所属玩家 UID。
- 正常服 CMD 22550、场景 3 响应的 tag 3 包含区域列表，tag 7 为场景。
  测试独立保存该响应，不把正常服的进度写入本地账号。
- 已识别响应 ANAGEOCEAFP 的客户端处理器
  `KDOCBHOOPDC.FKNEJLFLEAE`（RVA 0x4410ADC）从实例偏移 0x34 读取场景、
  0x20 读取区域列表，逐项调用 `ONCMHHCHJMM(scene,area,true)`（0x441CC2C）。
- MKILCJAFFNE 的处理器 `KDOCBHOOPDC.JCBBCCIGIDD`（RVA 0x4410F44）
  从实例偏移 0x28 读取场景、0x20 读取列表，调用同一个区域解锁方法，参数为 false。
  这确认其为实时区域解锁通知，而不是另一种锚点消息。
- 两条新增消息的 CMD 方法位于 0x454E130、0x7A87778；字段号来自原始描述符。
  反汇编记录保存在 `analysis/jar-build/map-area-native.txt`。

## 使用与复测

Java 17 编译完成，9 项地图区域测试连同原有 66 项测试全部通过（共 75 项）。
测试覆盖原始查询的处理器注册及完整收发路径、主世界/渊下宫/层岩巨渊的场景隔离、
正常服原始响应的区域布局、城市信息、空区域、单个及批量点亮通知、
packed/unpacked 区域列表。测试不连接真实玩家数据库。

最终产物为 `grasscutter-login48-v10.jar`，CRC、启动入口及依赖检查通过。
协议表只新增上面两条消息，原有 v9 规则以及功能解锁、控制台和传送字节码保持一致。
校验记录在 `analysis/jar-build/login48-v10-validation.json`。
2026-11-20 客户端实测通过：用户确认各地图底图已恢复，退出后重新登录仍正常。

在旧服务端窗口输入 `stop`，正常退出后运行 `run-login48.cmd`，
等待加载完成再重新登录。打开主世界地图，切换其他地图检查底图，
退出重登后再检查一次。已有解锁区域会在查询时自动同步。

若账号从未解锁地图，可在服务端窗口使用 `setProp @游戏UID unlockmap 1`，
再关闭并打开地图。`unlockall` 是功能菜单指令，不代替地图区域解锁。
