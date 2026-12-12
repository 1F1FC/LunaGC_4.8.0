# 皮肤与风之翼获取及更换同步（v28）

产物：`grasscutter-login48-v28.jar`。通过 `run-login48.cmd` 启动。
v28 更正 v27 中误认的皮肤场景通知，解决替换时黄圈超时、重登后才看到替换成功的问题。
详见 [皮肤替换超时修复](COSTUME_CHANGE_48_zh-CN.md)。

## 原因与修改

`give` 发放皮肤/风之翼物品后，原有 use-on-gain 流程已经更新玩家的解锁集合，
但获取通知 `AvatarGainCostumeNotify`、`AvatarGainFlycloakNotify` 没有 4.8 映射，
会被发送桥丢弃。登录通知 `AvatarDataNotify` 也遗漏已拥有皮肤和风之翼两个字段，
因此重新登录仍然无法看到已解锁列表。

本版补齐获取通知和登录列表，并补齐风之翼穿戴请求、回复、变化通知以及皮肤场景变化通知。
新增解锁时立即保存玩家，重复发放仍重新发送获取通知，不重复增加解锁记录。
已保存的旧解锁记录在重新登录时自动同步，无需重复发放。

| 消息 | 4.8 原始类型 | CMD | 字段 |
| --- | --- | --- | --- |
| AvatarDataNotify | NJLKJBEGHMF | 5123 | owned_costume_list=11、owned_flycloak_list=15 |
| AvatarGainCostumeNotify | ANNNDBIFEPD | 8597 | costume_id=4 |
| AvatarGainFlycloakNotify | LIIPCDKKCDM | 8117 | flycloak_id=12 |
| AvatarWearFlycloakReq | NOCAKLAIPFA | 2221 | avatar_guid=9、flycloak_id=10 |
| AvatarWearFlycloakRsp | NDLNPODGLKB | 2812 | retcode=4、avatar_guid=8、flycloak_id=9 |
| AvatarFlycloakChangeNotify | FKDFMGGLDCH | 3787 | flycloak_id=4、avatar_guid=12 |
| AvatarChangeCostumeNotify | GNJOACLHLGG | 20884 | entity_info=6 |

原始字段来自本地 `raw.pb`，CMD 来自已验证的 4.8 ARM64 返回函数。
客户端 `PCBGKACPOHP.BHBLOFNIMFB`（0x3b87cbc）把登录消息偏移 0x30、0x58
的列表分别写入皮肤/风之翼集合；获取通知处理器 `PBCHBOAILBO`（0x50c3c74）
和 `CLPHHEPLMMK`（0x50c3680）更新相同集合并通知装扮页。
风之翼更换请求来自 `MOHMJFMJHLN.BNPKFPEOJJA`（0x7311810）调用
`PCBGKACPOHP.GNBENLLHDPE`（0x3b9af28）。

## 使用与验证

关闭旧服务端，运行 `run-login48.cmd`，退出并重新登录游戏。
若此前发放后已保存，装扮页应直接显示已获取；否则可重新发放对应物品。
例如 `/give 340001` 解锁琴的海风之梦（皮肤 ID 200301），
`/give 140002` 解锁对应风之翼。`give` 使用物品 ID，皮肤 ID 与物品 ID 不总相同。
控制台中可使用 `give @UID 340001`、`give @UID 140002` 指定在线玩家。

新增 `CosmeticsProtocolTest` 使用原始 4.8 描述符、19 个皮肤物品和 15 个风之翼资源，
通过实际 `GiveCommand`、库存 use-on-gain、解锁和穿戴处理器验证。
测试替换数据库及住房副作用，覆盖获取通知、立即保存、旧存档列表同步、重复发放、
风之翼穿戴、皮肤场景广播、64 位角色 GUID、未拥有装扮拒绝以及恢复默认皮肤。
v27 在 v26 产物上运行 55 项测试，54 项失败，默认皮肤回复的既有行为通过；
当时的修复版 55 项全部通过，但皮肤场景通知测试使用了误认的消息，未能检测到替换超时。
v28 已按客户端实际模型替换路径更正测试，并覆盖全部 19 套皮肤和妮露的具体复现步骤。
v27 复现结果保留在 `login48-v27-repro-results.xml`，v28 结果见 `login48-v28-*`。
沿用既有测试范围，排除依赖默认 803/893 的一项祈愿表测试；工作区使用自定义 schedule 6666。
实际客户端画面、切换后外观及退出重登仍需游戏内复测。

本机证据和构建检查见 `analysis/jar-build/login48-v27-*`。
Lua 排查结果见 [Lua 日志原因说明](LUA_DIAGNOSIS_48_zh-CN.md)。
