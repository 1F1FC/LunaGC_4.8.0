# v68 口袋锚点传送与移除修复

基于 v67，修复放置口袋锚点后，点击地图上的“传送”没有传送且图标消失的问题。等待客户端验证，尚未提交或上传仓库。

## 原因与修复

此前将 `AnchorPointOpReq` 的操作类型解释反了：客户端 `1` 表示传送、`2` 表示移除；服务端原来把 `1` 当作移除。因此点击传送会删除实体、清空已保存的锚点并发送空地图列表，恰好表现为无法传送并且图标消失。此前自动测试沿用了错误的操作编号，未发现此问题。

本次纠正操作分支，使用明确常量 `TELEPORT = 1`、`REMOVE = 2`。传送继续使用保存的场景和位置，不删除锚点；主动移除才清理实体、记录和地图图标。保留 v67 的家园判断修复及 `/unlockall` 特殊锚点解锁。

已更正 `protocol/4.8/ui-v64-evidence.json` 中早先写反的说明。消息字段、CMDID、协议转换表和默认资源没有变化。

## 原始客户端证据

复核本地 Android 4.8.0_24603909_24822834 ARM64 客户端，以下地址均为 ARM64 地址：

- `ICIGHCALBML.OFOKFHPLNHG`（0x5168948）走传送流程，调用 `GAGCGPCEAAO.HBLPKKMJILL`（0x7c456bc）。后者将请求的操作值写为 `1`，锚点 ID 写入独立字段。
- `GAGCGPCEAAO.EANHJCDDHFJ`（0x7c4553c）发送操作值 `2`。
- 回复处理函数 `GAGCGPCEAAO.NGMJEHNDOJC`（0x7c453d0）仅在成功回复且操作值等于 `2` 时，从客户端锚点字典中移除该 ID（比较指令位于 0x7c45440）。

本地证据记录：`analysis/jar-build/v68-anchor-senders.asm`、`v68-anchor-receiver.asm`、`v68-anchor-ui.asm`、`v68-anchor-callbacks.txt`。

## 验证

- 新增 7 项测试，直接构造原生 4.8 请求字节，覆盖连续三次传送、序列化重载后传送、主动移除实体和图标、传送被拒绝、多人限制、过期请求 ID 和未知操作。
- 将新增测试放到保留的 v67 JAR 上运行，7 项中 4 项失败，确认能复现旧版操作反转；使用修复版后全部通过。
- 完整回归 1205 项通过，失败、错误、跳过均为 0。延续两项已记录排除：启动真实服务的 `GrasscutterTest`，以及自定义祈愿表与默认夹具不匹配的 `FeatureProtocolTest.defaultBannerTableLoadsAndAnswersTheWishEntry`，不计入上述测试数。
- Java 17 编译、JAR 打包、ZIP CRC 和编译输出一致性检查通过。与 v67 相比，仅修改操作处理类和三个包含版本号的类；依赖及资源一致。
- 两个直接启动脚本的 `-v` 检查均输出 `2.0.8-local-v68`，退出码 0。尚未代替客户端实测。
- `run-login48.cmd` 与 `start_config.cmd` 指向 v68，`grasscutter.jar` 同步更新。保留 v67 和现有配置，未自动重启运行中的服务。

JAR：`grasscutter-login48-v68.jar`

SHA256：`ca5392821c59385e1e980c618c3330205da5a7d20dcfb2f37cd50c9582cf6e67`

构建日志：`analysis/jar-build/login48-v68-final-build.log`

校验报告：`analysis/jar-build/login48-v68-validation.json`

## 客户端复测

1. 在旧服务控制台执行 `stop`，运行 `run-login48.cmd`，确认使用 v68 后重新登录。
2. 在提瓦特普通地面重新放置口袋锚点。旧版点击传送已经误删除并保存的锚点无法仅靠重登恢复，需要重新放置。
3. 传送离开该地点，点击地图上的口袋锚点并选择“传送”，检查角色到达放置位置，图标和实体仍保留。
4. 再次传送离开并返回；重登后再做一次传送，检查图标与有效期保留。
5. 主动选择“移除”，检查图标和实体消失，重登后仍已移除。

测试环境的传送检查验证请求进入正确的服务端传送分支，实际客户端加载、落点和显示仍待上述实测。验证通过后再上传仓库。
