# 4.8 默认 GC 指令机器人

当前版本：`grasscutter-login48-v11.jar`，使用仓库根目录的 `run-login48.cmd` 启动。

## 使用

1. 在旧服务端窗口输入 `stop`，等待正常退出。
2. 重新运行 `run-login48.cmd`，等待“加载完成”。
3. 完全退出并重新登录游戏，打开好友列表。
4. 选择 **GC指令机器人（UID 99）**，私聊发送 `/help`，查看可用指令。

所有现有账号和以后新建的账号登录时都会收到机器人好友资料，无需手动添加好友，
无需执行数据库迁移或重新运行 `unlockall`。机器人显示在线。
带 `/` 或 `!` 前缀的指令沿用账号原有权限。

机器人的昵称、签名、头像等仍由 `config.json` 的 `server.game.serverAccount` 控制。
本机仅将该账号的昵称和签名改为“GC指令机器人”和“私聊发送 /help 查看指令”；
其他配置保留。原配置备份位于本机 `analysis/jar-build/config-before-v11.json`。

## 原因与修复

仓库已有 UID 99 虚拟指令账号及私聊指令入口，但 4.8 好友列表响应的转换规则缺少好友数组，
导致服务器构造的机器人资料被丢弃。此外，聊天记录请求/响应缺少适配，聊天消息缺少接收方字段。

- 登录结束、在线注册完成后，等待已有的好友加载任务完成，发送包含机器人及原有好友的完整列表。
- 每次生成列表都加入同一份虚拟机器人资料，并过滤旧存档可能存在的重复 UID 99 条目。
- 补齐好友数组、聊天收发对象和聊天记录查询/响应的 4.8 字段转换。
- 修复关闭欢迎语和欢迎表情后查询最近聊天可能出现的空记录异常。
- 不为每个账号创建真实的 UID 99 玩家存档或批量写入好友关系。

## 协议证据

字段号来自工作区 4.8 ARM64 客户端及用户此前正常服的本地记录。
好友列表响应 `FBGIFADHFLK`（CMD 3022）的 tag 11 是好友数组；正常服记录中含 UID 99。
客户端 `PCBGKACPOHP.FKFIFPOPING`（RVA `0x50C0C54`）读取对应数组，
并依据 `FriendBrief` 的 `is_game_source` 字段（tag 25）更新游戏好友列表。
客户端默认好友快照可在登录时下发；本次未猜测或注册未确认的空请求编号。

| 消息 | 原始名称 | CMD | 本次明确补齐的字段 |
| --- | --- | --- | --- |
| GetPlayerFriendListRsp | FBGIFADHFLK | 3022 | friend_list=11 |
| ChatInfo | EALHFINDFHO | 嵌套消息 | sequence=3、to_uid=9 |
| PullPrivateChatReq | BLPFELPEDGG | 3497 | target_uid=2、pull_num=11、from_sequence=13 |
| PullPrivateChatRsp | BABANHJGCIJ | 6747 | chat_info=6、retcode=9 |
| PullRecentChatReq | GLGOLEHEHMF | 29472 | begin_sequence=6、pull_num=11 |
| PullRecentChatRsp | IAAPNEMFJDM | 907 | chat_info=11、retcode=13 |

保留已有 PrivateChatReq（CMD 21068）和 PrivateChatNotify（CMD 6371）的正确映射。
聊天请求的类型通过客户端泛型对象池的元数据实参确认：
`BMCPHPJLPLA.JMJDAJPDNAN`（RVA `0x5FF7590`）创建 `BLPFELPEDGG`，
`BMCPHPJLPLA.IONJKFANJKF`（RVA `0x5FF7F2C`）创建 `GLGOLEHEHMF`。

## 验证

测试使用独立的原始客户端消息描述符解码输出，同时走实际请求分发、聊天系统、
指令分发及机器人回复流程；不启动真实游戏服务或连接玩家数据库。
覆盖多个空好友账号、已有好友及旧 UID 99 去重、重复读取、`/help`、权限拒绝/允许、
表情、聊天记录、关闭欢迎语、退出清除当前账号聊天。

Java 17 编译打包完成，86 项测试通过（包含 11 项本次好友/聊天测试）。
JAR 压缩条目 CRC 检查通过，启动脚本已切换至 v11。
详细结果见本机 `analysis/jar-build/login48-v11-validation.json`。
运行时仅更改表内六种消息；v10 的其余协议规则保留。
2026-11-20 用户实测确认：机器人已出现在好友列表中，私聊指令回复正常，退出重登后仍正常。
