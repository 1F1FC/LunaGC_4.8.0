# 4.8 登录连接修复

运行修复版：关闭旧服务端，双击仓库根目录的 `run-login48.cmd`。
它使用 Java 17 启动 `grasscutter-login48-v7.jar`，继续使用仓库根目录的配置、数据库和资源。
v7 增加启动窗口的普通指令输入，登录与进场沿用下文已经实测通过的 v6 修复。
旧 `grasscutter.jar`、`grasscutter-login48.jar`、v2、v3、v4、v5 和 v6 保留用于回退。
当前运行中的 Java 进程不会因为生成了新 JAR 自动更新。

本机 RSA patch 客户端仍会加密游戏数据包，因此 `config.json` 中
`server.game.useXorEncryption` 必须为 `true`。已修正本机配置，修改后需要重启服务端。
RSA patch 与游戏包的 XOR 是两件事，不能因为使用了 RSA patch 就关闭 XOR。

## 进门白屏的实机诊断

2026-11-18 的 `session-debug.log` 显示：进门后连接一直停在 `WAITING_FOR_TOKEN`，
首包报 `Bad magic const1=-29633 (expected 17767)`，没有进入游戏 Token 处理。
当时配置为 `useXorEncryption=false`，服务端把密文直接当成明文包解析。

用仓库的 `dispatchKey.bin` 解密日志中的首包头后，包头为
`45 67 10 72 00 0b 00 00 01 bf`：魔数 `17767`、CMDID `4210`
（`GetPlayerTokenReq`）、头长度 `11`、载荷长度 `447`，总长度正好 `470` 字节。
同样能还原后续 CMDID `1922` 的 `PingReq`。这证明初始密钥匹配，首个阻塞点是
服务端未执行 XOR 解密。

启用 XOR 后的实测又定位到两项独立问题，已包含在 v2 中：

- 老角色存档的地图标记枚举名称为 `MapMarkPointType_NPC` 等，当前 Java 枚举名称为
  `MAP_MARK_POINT_TYPE_NPC`。Morphia 读取时抛出异常，Token 请求中断。现在在解码
  `MapMark` 之前兼容旧的 `MapMarkPointType_` 和 `MapMarkFromType_` 名称。
  标记位置、名称、任务和怪物 ID 保留；不执行数据库批量修改、不删除角色或标记。
- 新账号能完成服务端 Token 处理，但客户端仍发送初始密钥下的心跳，没有发出
  `PlayerLoginReq`。早期检查证明了服务端使用的 RSA 算法和 seed 自洽，
  但未证明客户端把密文和签名从相同字段取出；v3 修正了这个检查遗漏。
  单独调用旧 JAR 的 `Kcp.send` / `flush` 复现了
  `NoClassDefFoundError: net/openhft/hashing/LongHashFunction`：本地 KCP JAR 在
  发送数据段时调用 XXH3 校验函数，但构建未声明其依赖。收包和 ACK 路径不需要这个类，
  因而表现为能连接、服务端记录 SEND、客户端却始终收不到 Token 数据回包。
  v2 在构建中加入 `net.openhft:zero-allocation-hashing:0.16`，随可执行 JAR 一起打包。

新配置的 XOR 默认值也改为 `true`。已有配置继续以 `config.json` 为准。
重启后再次进门，需要检查客户端是否实际发出 `PlayerLoginReq`，然后才能判断进场协议。

## v3：进门后错误 4309-0

v2 实机能发出 Token 回包，但客户端没有发出 `PlayerLoginReq`，而是显示 4309-0。
此前对两个混淆字符串字段的用途判断相反。原始描述符只能证明它们都是字符串，
不能证明哪个是密文、哪个是签名；旧的描述符测试因此没有发现错误。

重新追踪 Android 4.8 的原生解析和 RSA 处理：

- `IELLIPNEHJG.OCFDKLJPHAA` 在 `0x5DF6714` 识别 tag `0x8AA`
  （字段 277），将值写入偏移 `0x28`；在 `0x5DF688C` 识别 tag `0x1FDA`
  （字段 1019），写入偏移 `0x80`。
- `PCBGKACPOHP` 的 `0x3B7FBE8` 回调先取 `0x80`，Base64 解码后用客户端私钥
  解密。`0x3B81608` 再取 `0x28`，Base64 解码后作为 `VerifyData` 的签名参数，
  数据参数为前一步解密的 seed。验证失败或解密异常均能到达 4309 分支。
- 正确用途为 `server_rand_key=1019`、`sign=277`。v3 已交换这两个字段的写入值，
  RSA 算法、8 字节大端 seed 和明文签名保持一致。

新增测试使用临时生成的两对 RSA 密钥，按客户端实际字段读取回包，验证解密、签名、
seed 异或及高位数值；不使用真实账号 token 或客户端私钥。
相同的独立客户端检查运行最终 v2 JAR 会解密失败，运行最终 v3 JAR 通过。
日志改为“token response queued; waiting for PlayerLoginReq”，避免把服务端入队等同于客户端接受。

## 正常 4.8 私服对照

2026-11-19，用户使用同一客户端、同一 RSA patch 连接可以正常游玩的私服，并重新登录。
只记录了该用户与所选私服地址之间的网络流量，没有向对方服务器发送分析探测或重放请求。
记录结束后已停止 PktMon 并移除本次筛选器。

对正常服实际 `GetPlayerTokenRsp` 的离线检查确认：字段 1019 的密文能用匹配的客户端密钥
解密为 8 字节；字段 277 的签名能用本地 SigningKey 对应公钥验证这 8 字节。
这独立支持 v3 的字段修正。正常回包还包含字段 13，未包含字段 326；这些差异本身不作为故障结论。

利用该会话的信息还原了 469 条后续游戏消息，包含 `PlayerDataNotify`、`AvatarDataNotify`、
`PlayerEnterSceneNotify`、`EnterScenePeerNotify` 等，可用于后续对照本地进场阶段。
记录未覆盖全部客户端上行包，不能当作完整协议或完整登录请求序列。

原始记录及明文仅保存在被 Git 忽略的 `analysis/jar-build/reference48/`。
不把其他服务器的账号 token、角色资料或回包原样写入本地服务端实现。
正常服配置备份为游戏目录中的 `Astrolabe.reference48-20261119-003951.ini.bak`；
当前 `Astrolabe.ini` 已切回 `http://127.0.0.1:8088` 以复测本地服务端。

## v4：登录后白屏超时

用户实测 v3 能显示 UID，日志也首次出现 `PlayerLoginReq(9286)`；
之后却发送旧 `PlayerEnterSceneNotify(23590)`、旧角色通知及旧心跳应答。
4.8 对应进场通知为 4684。另有缺失的 `scene3_block3998.lua`，
导致每个场景更新周期在 `block.groups.values()` 处异常。

v4 增加运行时转换层，复用本地角色与业务数据，对已恢复语义的消息递归转换编号和字段。
覆盖玩家资料、角色与队伍、背包、场景与实体、世界属性、主机与时间、心跳及进场应答。
Map 消息值、packed 列表、64 位 GUID、oneof 嵌套消息均参与转换。
没有确认映射的字段会省略，消息会记录并跳过；不继续发送旧编号碰撞到其他 4.8 消息。
广播时创建新的发送包，避免重复转换共享包对象。

补充映射保存在 `protocol/4.8/runtime-overrides.json`。以下证据来自原始描述符、
原生处理函数和用户正常会话，不使用正常服角色内容作为本地角色数据：

| 消息 | 4.8 编号 | 关键布局 |
| --- | ---: | --- |
| PlayerDataNotify | 26955 | prop_map=2, server_time=7 |
| AvatarDataNotify | 5123 | avatar_list=12, choose_avatar_guid=6, avatar_team_map=14 |
| PlayerEnterSceneNotify | 4684 | scene_id=4, token=11, pos=15 |
| EnterScenePeerNotify | 6031 | token=4, dest_scene_id=7, peer_id=15 |
| PlayerEnterSceneInfoNotify | 27195 | avatar_enter_info=2, cur_avatar_entity_id=6, token=8 |
| SceneTeamUpdateNotify | 29164 | scene_team_avatar_list=8 |
| SceneEntityAppearNotify | 21014 | entity_list=8, appear_type=4 |
| ServerTimeNotify | 7333 | server_time=9 |
| WorldDataNotify | 9673 | world_prop_map=4 |
| HostPlayerNotify | 21936 | host_uid=2, host_peer_id=7 |
| PlayerGameTimeNotify | 7326 | game_time=7, uid=8 |
| WorldPlayerRTTNotify | 20112 | player_rtt_list=14 |
| PingRsp | 26637 | client_time=7 |

进场响应按正常会话的顺序为 3286、4049、8002、2596，token 分别位于 15、11、10、10。
原生 `0x50BF548` 处理第二个响应并进入 SceneInitFinish 加载阶段 8。
Post 请求为 25078，token 在字段 1。
三个只含 token 的请求已确认编号和字段为 3164/13、2166/11、22854/8。
v4 最初按同一 token 的 Ready→Init→Done 状态流程绑定这三个请求。
01:19:50—01:19:59 本地实测与客户端日志确认了 Ready=2166、Init=22854、Done=3164；
v5 使用固定对应关系，检查本地 token、拒绝跳过阶段，并防止重复包推进阶段。

缺失场景区块现在保持空组集合和可查询的空索引，并只尝试加载一次。
这修复持续异常，不会补造缺失的地图、怪物或任务资源。

运行 `python scripts/proto48/runtime.py` 可从已提取的描述符和映射重新生成
`src/main/resources/proto48/runtime.json`；正常 Java 构建直接使用已生成的资源。
测试使用独立的 4.8 原始描述符检查真实 Java 业务对象的转换结果，
并覆盖进场 token、重复请求、错误 token、嵌套地图、GUID、实体与缺失脚本。
编译和测试通过仅代表实现检查通过，最终是否进入场景仍以本地客户端复测为准。

## v5：首次进场后资源弹窗与重新登录死锁

用户确认 v4 首次成功进入游戏，随后弹出资源异常并返回登录界面。
本机客户端日志也完整记录了 SceneInitFinish、EnterSceneDone、PostEnterScene 以及
`EnterScenePostFinish`，表明进场协议流程已贯通。

重新登录时，JVM 线程快照报告了真实 Java 死锁：场景更新持有同步场景表的锁，
创建怪物实体时等待 World 锁；重登的旧角色退出持有 World 锁，等待场景表锁。
v5 先在锁内复制场景列表，再在锁外执行场景更新。新增并发测试重现相同的锁交错，
验证重新登录读取场景和场景分配实体 ID 能同时完成。
v4 死锁进程无法完成正常关闭，保存线程快照后只终止了本次启动的 v4 Java 进程。

资源弹窗之前，客户端记录 `No Ground Under Init! (2747.0, 194.1, -1719.0) ground:-50000`。
本地 `PlayerEnterSceneNotify` 漏掉当前场景标签，正常服同消息包含标签。
v5 为登录、传送和家园入口发送目标场景的已有标签，不修改玩家位置或清空进度。
这修正了已确认的缺失数据；是否消除资源弹窗需要客户端复测，不能仅凭无地面日志保证。
本地资源表还含有较新版本内容，缺失脚本与版本差异不会因协议转换自动补全。

v5 最终 JAR 已通过 46 项定向测试，失败、错误与跳过均为 0；压缩条目 CRC、
启动入口与 KCP 必需依赖检查通过。使用最终 JAR 单独验证 RSA 字段解密和签名、
KCP 数据段发送、正常服样本中的角色 GUID 与场景/武器实体关联，均通过。
Java 17 实际启动后，HTTP 8088 和游戏 22101 端口正常监听并显示“加载完成”。
这些检查不代替客户端对资源弹窗及重复登录的验证。

产物校验：`analysis/jar-build/login48-v5-validation.json`。
SHA-256：`afacca5523d5cfe5fd42ed0453b456325c2d31f20e8a1e621e0883d82c99fc9c`。

用户实测 v5 每次都能进场，不再超时，但资源异常弹窗仍在，背景地图和角色完整。
因此场景标签补发没有解决这个弹窗；客户端 `No Ground Under Init` 所在原生分支
只记录日志，不能据此把它认定为弹窗来源。v5 复测后的线程快照未发现死锁。

## v6：技能资源标识在转换中丢失

对照实际发包发现 `SceneTeamUpdateNotify` 的 `AbilityControlBlock` 含 31 个
`AbilityEmbryo`，但每条仅剩 `ability_id`。两个 fixed32 技能资源标识因混淆名称
尚未恢复而被转换器省略；客户端无法据此找到技能配置。

正常服样本提供了独立的语义依据：`BDBECIOOLAF` 字段 2 与
`Avatar_Component_Initializer`、`Avatar_SprintBS_Invincible` 等 8 个已知技能名的
131 哈希对应，字段 3 在全部 47 条中均等于 `abilityHash("Default")=1178079449`。
因此显式恢复字段 2 为 `ability_name_hash`、字段 3 为
`ability_override_name_hash`，由生成器按字段用途和 fixed32 类型加入运行时规则。
继续使用本地角色和技能配置，不复制正常服技能列表。

新增测试从嵌套队伍消息一直校验到原始 4.8 描述符中的两个 fixed32 字段，
包括最高位全为 1 的值和转换往返。修复前该测试失败；独立运行最终 v5 JAR
读取正常服样本，也会报告 `Ability resource hash lost`。
2026-11-19 用户实测 v6：可以成功进入游戏，资源异常弹窗消失。
结合 v5 已确认的重复进门不再超时，本次登录与进场故障修复已获客户端验证。
用户说明仍有许多游戏功能不可用，并决定后续再修；当前不代表完整兼容 4.8。

v6 的 47 项定向测试全部通过，最终 JAR 的独立 RSA、KCP、实体关联检查通过。
使用最终 JAR 转换正常服样本，全部 47 个技能的两个资源标识均完整保留，
默认配置标识与已知技能名称检查通过；同项检查对最终 v5 JAR 会失败。
JAR 的 CRC、入口和依赖检查通过，校验报告为
`analysis/jar-build/login48-v6-validation.json`。
SHA-256：`f0652f947e67f0a9f2e3662ee3b4b5fb8cd98fb4dbab056b71a77a2c037f0c1c`。

## 诊断与改动

最初修复前的日志显示 HTTP 账号验证和 combo token 交换成功，游戏连接日志为空。
客户端日志停在 `OnChooseServer` 附近，因此不能把这次弹窗简单认定为某个游戏数据包的解码错误。
代码中确认了以下登录阻碍，并作了修复：

- `useXorEncryption=false` 时，`query_cur_region` 原先返回写死的历史 RSA 数据，忽略本机配置。现在两种配置都使用实际区服地址、端口和 dispatch seed 生成响应；RSA 回包与游戏数据包的 XOR 开关分开处理。
- 4.8 的 `GetPlayerTokenRsp`、`PlayerLoginReq`、`PlayerLoginRsp` CMDID 分别改为 `6796`、`9286`、`27522`。
- Token 请求的 `key_id` 读取字段 `43`，不再把字段 `1226` 当作 RSA key ID。账号和 token 分别读取字段 `9`、`10`，客户端随机密钥读取 `450`。
- Token 回包按 4.8 布局编码，包含 `uid=10`、`account_uid=1`、`token=2`、`key_id=326`、`server_rand_key=1019`、`sign=277`、`retcode=14`。账号 ID 与玩家 UID 分开传递。
- 后续 `PlayerLoginReq` 从字段 `8` 读取 token；登录响应的 `retcode=2`、`game_biz=9`、`res_version_config=365`。
- Token 交换后启用会话密钥；登录响应随会话密钥发送。RSA 交换失败会报告具体错误，不再用无效的固定字符串伪装成功。
- 恢复对账号 token 的验证，避免只按账号 ID 接受连接。

字段结构和 CMDID 来自本地已校验的 4.8 原始协议。`server_rand_key`、`sign` 的用途以 v3 重新追踪的原生数据流为准：`0x80` 为密文，`0x28` 为签名。这里仅在登录代码中使用独立编码器，没有覆盖全部旧生成协议类。

## 验证结果与范围

- Gradle 编译和打包通过。
- 7 项测试通过：使用独立的、保留混淆名称的 4.8 原始描述符生成请求和解码回包，覆盖 RSA 字段、账号 ID、token、错误码、无 RSA 的 seed、截断数据及 CMDID。
- v2 新增 18 项 BSON 存档映射测试，覆盖全部旧地图标记类型及来源、当前格式往返、标记内容保留、未知名称不静默改义。
- v2 新增 2 项 KCP 发送和重组测试，覆盖 800 字节 Token 大小回包及 4096 字节分片；独立运行最终 JAR 发包检查通过。合计 27 项测试通过。
- v3 新增 4 项 RSA 回包消费测试，包含零、负值和 64 位最高位。上述 31 项测试全部通过，最终 v3 JAR 的独立 RSA 字段检查和 KCP 发包检查通过。
- 隔离启动区服接口，通过 21 项 HTTP 检查：游戏 XOR 开关两种状态、UA/RSA 响应、实际地址/端口/seed、RSA 解密及签名验证、错误区服和错误参数。
- 本地 v3 已启动用于复测。已观察到旧版本的 HTTP 登录和服务端 Token 处理，尚未完成本地客户端进场验证。

这不是完整的 4.8 协议移植。其他游戏数据包和进场流程仍存在旧布局、未识别的 CMDID；资源加载日志也提示圣遗物权重缺失。修复版解决了上述已确认的登录代码错误，客户端能否进一步进场仍需实测。

复测时可以查看 `logs/latest.log` 中的新 `query_cur_region/os_usa`、KCP 连接、`[TokenReq]` 日志。
如果仍然失败，这些日志能区分区服响应、RSA 密钥不匹配、Token 请求和后续进场失败，避免继续凭弹窗猜测。

本机构建日志：`analysis/jar-build/login48-build.log`。
本机区服检查日志：`analysis/jar-build/dispatch-smoke.log`。
v2 构建日志：`analysis/jar-build/login48-v2-build.log`。
旧 JAR 发包失败复现：`analysis/jar-build/kcp-missing-dependency-repro.log`。
实测 RSA 回包检查：`analysis/jar-build/captured-rsa-handshake-check.json`（仅包含检查结果）。
该早期报告只检查服务端假设的字段用途；v3 的独立客户端检查为
`analysis/jar-build/token-wire-v2-check.log` 与 `token-wire-v3-check.log`。
v3 构建日志和产物校验为 `analysis/jar-build/login48-v3-build.log`、`login48-v3-validation.json`。

重新构建：按 `JAR_zh-CN.md` 设置 Java 17 和 Gradle，使用
`-PskipHandbook=1 -PjarFilename=grasscutter-login48-v3 test --tests io.grasscutter.protocol48.LoginMessagesTest --tests io.grasscutter.protocol48.TokenHandshakeTest --tests io.grasscutter.database.MapMarkCompatibilityTest --tests io.grasscutter.network.KcpTransportTest jar`。
