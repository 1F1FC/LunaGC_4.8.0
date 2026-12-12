# 4.8 个人资料编辑修复（v15）

点击派蒙菜单的“编辑资料”没有反应，以及头像、昵称、签名、生日、名片不能修改，
涉及同一组尚未完整接入的资料协议：多个请求没有运行时映射，生日子消息没有月份、
日期字段，头像请求还把 4.8 的头像配置编号误当成角色编号。

## 修复内容

- 接入个人资料查询，返回已有资料，恢复编辑入口。
- 接入昵称、签名、名片修改和已拥有名片列表，允许清空签名。
- 补齐生日月份、日期转换，保留日期合法性与只能设置一次的校验。
- 接入 4.8 头像列表查询，按本地头像配置和玩家已有角色、时装等条件返回可用头像。
- 选择头像时保存独立的 `profilePictureId`，保留旧角色编号作为兼容显示数据。
  修改应答、个人资料、在线信息和好友资料均发送完整的头像信息。
- 修改成功后保存；旧存档只有角色头像编号时自动解析对应默认头像，无需迁移数据库。
- 补齐名片展示列表请求，保存资料页的角色与名片展示设置。
- 忽略资料展示中已不存在的角色，避免其阻止资料页打开。

## 协议证据

| 消息 | 原始 4.8 类型 | CMD | 相关字段 |
| --- | --- | --- | --- |
| GetPlayerSocialDetailReq | PBNMJIDHMGH | 22858 | uid=1 |
| SetPlayerHeadImageReq | IINDCNICEOD | 27353 | 头像配置编号=11 |
| SetPlayerNameReq | FNNIJOOLCCD | 6348 | nick_name=12 |
| SetPlayerSignatureReq | OGELEPCJBGK | 3467 | signature=15 |
| SetNameCardReq | KGMNLMCONDI | 9666 | name_card_id=2 |
| GetAllUnlockNameCardReq | CCBMKNONJFE | 1860 | 空请求 |
| GetAllUnlockNameCardRsp | GGPELELLDJH | 25489 | retcode=12、name_card_list=15 |
| UpdatePlayerShowNameCardListReq | PKKHCFMEFPH | 50 | show_name_card_id_list=4 |
| GetProfilePictureDataReq | HKPKGEICGEC | 23900 | 空请求 |
| GetProfilePictureDataRsp | HNDCNCAPOIC | 23999 | retcode=7、头像配置编号列表=12 |

生日 `GGNFNHLDFIH` 为 month=1、day=2；头像结构 `HMBHHCHGEPF` 的
head_image_id=3，与旧的 avatar_id=1、costume_id=2 并存。

头像列表两条消息没有旧 Java 协议类，由 `ProfileMessages48` 按原始 4.8 布局编码，
仅对这两条消息使用原生布局。其他请求及应答继续走已有转换流程。
旧 `SetPlayerHeadImageReq.avatar_id` 字段在转换后承载头像配置编号，处理器明确按头像表解析。

原始结构取自本地已验证的客户端描述符，并核对 ARM64 客户端发送调用：
昵称 0x506C4E0，签名 0x4066BC4，头像 0x894AF38，名片 0x640FFBC。
名片列表的发送调用 0x64100E0 与接收通知 0x2A9 对应；
头像列表的发送调用 0x8949C58 与接收通知 0x59F 对应。
生日选择窗口在 0x4B3D554 分别向消息偏移 0x20、0x1C 写入月、日。
本机证据记录在 `analysis/jar-build/profile-4.8-evidence.json` 及 `profile-*-native*` 分析文件中。

## 验证与使用

`ProfileProtocolTest` 使用独立的原始客户端描述符，以及本地 127 条头像配置快照。
通过实际请求路由执行资料修改，验证中文昵称、签名及清空、角色和时装头像、
头像与名片列表、生日成功与错误应答、展示设置、保存后重新加载的资料。
测试只替换数据库写入，不操作真实玩家存档。

Java 17 编译及 JAR 打包通过；本次 26 项资料测试和之前的 118 项回归测试全部通过，
合计 144 项，无失败、错误或跳过。保存重载测试使用资料字段快照，不连接真实数据库。
JAR 压缩条目 CRC 检查通过；除本次资料相关类和协议规则外，v14 的其他条目保持一致。

启动脚本使用 `grasscutter-login48-v15.jar`。旧服务端输入 `stop` 正常关闭后，
运行 `run-login48.cmd`，等待“加载完成”再完全退出并重启客户端。
逐项修改资料，并退出重登检查保存情况。生日仅在尚未设置时测试，仍遵循一次设置规则。

2026-11-20 客户端实际复测通过，用户反馈：“修复成功，功能都正常”。本机构建记录：`analysis/jar-build/login48-v15-validation.json`。
