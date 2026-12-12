# 4.8 unlockall 修复（v9）

## 原因与修复

旧版执行 `unlockall` 后会修改玩家的 `openStates`，但 4.8 协议桥缺少
`OpenStateChangeNotify` 和 `OpenStateUpdateNotify`。游戏会话直接丢弃这两条
出站通知，因而出现“指令提示成功，游戏没有解锁效果”，重新登录也无法同步。

v9 补齐两条通知的原始类型、CMDID 和 map 字段转换。指令现在保存玩家数据，
并重新发送全部可批量解锁的功能状态。即使以前执行过指令、服务端数据已经为 1，
再次执行也能同步给客户端。实时通知继续使用 Change，让客户端触发功能界面刷新；
重新登录使用 Update 恢复完整状态。

保留原有指令范围：解锁功能开放状态，不增加角色、物品或完成任务。
不批量打开状态 48（全局区域限制）；保留已有的非零值。关闭树脂使用时，
通知中的树脂状态与登录时一致为 0。

## 协议证据

| 消息 | 4.8 原始类型 | CMDID | 服务端旧字段 → 4.8 字段 |
| --- | --- | --- | --- |
| OpenStateChangeNotify | DDBAKABBLOI | 27422 | open_state_map：8 → 11 |
| OpenStateUpdateNotify | DFLJNLJIFEM | 7645 | open_state_map：4 → 11 |

两条消息的 map 均为 `map<uint32,uint32>`，原始字段名 `IKHKNAEEBNC`，
实例偏移 0x20。map entry 的 key/value 仍为 protobuf 固定字段 1/2。
编号分别由 ARM64 RVA 0x766DA9C、0x67E0184 的 CMD 方法确认。

原生处理路径（本地 4.8.0_24603909_24822834 ARM64 dump 与 ELF）：

- `PCBGKACPOHP.GOMHJCBIOJP`，RVA 0x50C0044，是已识别的
  `SetOpenStateRsp` 处理器（NAHGBBJGONE，CMD 24955）。成功响应进入
  `PCBGKACPOHP.LNGFPLKGMPJ(uint,bool)`，RVA 0x50C65D0。
- `PCBGKACPOHP.CPPEAEJKNGC`，RVA 0x3B8EC18，处理 DDBAKABBLOI。
  它从偏移 0x20 读取 map，并逐项调用同一个 0x50C65D0，更新状态及功能界面。
  因此它对应 Change 通知。
- `PCBGKACPOHP.CGEMCLKIOJC`，RVA 0x50B5C14，处理 DFLJNLJIFEM。
  它先调用 0x7E8819C 清空/初始化状态存储，再遍历 map，按值是否非零调用
  `AGNFAOMFEJN.LNGFPLKGMPJ(uint,bool)`（0x7E884B4），最后触发整体刷新事件。
  因此它对应登录时的 Update 通知，数值 0 必须保留。

不按旧版字段号、两个消息的结构相似程度或抓包中的其他 map 猜测语义。
`src/test/resources/protocol48/openstate-4.8.pb` 直接提取自原始描述符
`analysis/proto48/raw.pb`，独立于运行时转换表。

## 使用与复测

Java 17 构建通过；9 项新增测试连同原有 57 项测试全部通过（共 66 项）。
覆盖两种原始通知布局、单个与多个状态、0 值与 uint32、登录默认值与保存值、
树脂配置、指令保存顺序、重复执行、旧账号恢复及限制状态的排除。
测试使用替代玩家记录保存和发包，不连接真实玩家数据库。

最终 JAR 的 CRC、启动入口、运行依赖、协议资源一致性检查通过。
相较 v8，协议表仅新增上述两条消息，原登录、场景、技能和锚点规则保持一致。
校验记录为 `analysis/jar-build/login48-v9-validation.json`，
客户端实测已通过：用户确认功能菜单已解锁，退出后重新登录仍然有效。
以下步骤保留供后续使用和复测。

1. 在旧服务端窗口输入 `stop`，正常关闭后运行 `run-login48.cmd`。
2. 等待服务端加载完成，使用原账号登录游戏。
3. 在服务端窗口输入 `list` 核对游戏 UID，然后输入 `unlockall @游戏UID`。
   例如 UID 为 3333 时使用 `unlockall @3333`。游戏内对自己执行时使用 `/unlockall`。
4. 检查之前未开放的功能菜单，再重复执行一次并重新登录，确认仍保持开放。

这条指令开放功能入口。具体功能的玩法处理仍取决于服务端的实现。
