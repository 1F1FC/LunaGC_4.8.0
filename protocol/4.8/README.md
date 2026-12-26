# 原神 4.8 协议静态解混淆结果

仓库：`cnwhhaha/Grasscutter_4_8_0`，分支 `development`，基于提交 `1332433dfa30e959bea58fb31cbf3cc4bd14bc55`。

本目录提供完整的 **4.8 协议结构和部分名称恢复**。保留全部未解决字段和消息，不把猜测当作已知名称。没有完成 100% 名称恢复，也没有完成 Grasscutter 的 4.8 移植或实机进场验证。

## 结果

| 内容 | 总数 | 本轮结果 |
| --- | ---: | ---: |
| 消息，包括嵌套消息 | 4,470 | 1,518 个可读名称，约 34.0% |
| 枚举，包括嵌套枚举 | 216 | 129 个可读名称，约 59.7% |
| 字段出现次数 | 12,812 | 7,830 个可读名称，约 61.1% |
| 含 CMDID 的消息 | 3,019 | 全部数值通过本地 ARM64 返回指令核对；其中 708 个消息名称已识别 |
| oneof | 88 组、494 个分支 | 分支编号全部与 dump 中的 case 枚举一致 |
| 拆分文件 | 4,600 | 全部通过 protoc 编译 |

名称来自结构匹配、类型引用传播、已知字段传播及交叉参考，属于有证据的推断；除另有说明外，不是客户端中直接读出的原文。编译和序列化校验只能证明结构保持，不能证明每一个语义名称都正确。六个有冲突的类型保留原名，详情见 `mapping.json` 的 `type_conflicts`。

## 文件

- `4.8.deobfuscated.proto`：完整协议，保留原始字段类型、字段号、枚举数值及 oneof 关系。
- `split/`：按顶层消息和枚举拆分、补齐 import，便于生成与 Grasscutter 习惯一致的 `*OuterClass`。
- `nameTranslations.json`：无冲突的平面名称翻译表；未解决名称不包含在表中。
- `typeTranslations.json`、`fieldTranslations.json`：单独的类型表和字段表。
- `mapping.json`：逐消息、逐字段映射及证据，包含匹配来源、冲突、字段号和拆分文件索引。
- `cmdids.json`、`cmdids.csv`：全部 3,019 个 CMDID、原始类型、当前名称、ARM64 方法地址及指令字节。
- `repository-opcode-diff.csv`：与仓库当前 `PacketOpcodes.java` 的比较。702 项不同，2 项相同，1,477 项尚未识别；“未识别”不表示旧值正确。
- `PacketOpcodes48.java`：708 个已识别消息的常量参考，未覆盖全部旧常量。
- `unresolved-types.csv`：保留原名的类型及原因。
- `4.8.descriptor.pb`、`4.8.split.descriptor.pb`：编译后的描述符集合。
- `validation.json`、`manifest.json`：校验结果及输入/输出 SHA-256。
- `source-manifest.json`：输入来源、固定提交与内容指纹。

`nameTranslations.json` 使用普通的“原名 → 新名”字典。不同工具的 NT 格式可能不同；需要作用域时以 `typeTranslations.json` 和 `mapping.json` 为准。

## 登录与进场的重要差异

| 消息 | 4.8 原始类型 | 仓库当前 CMDID | 本轮 4.8 CMDID |
| --- | --- | ---: | ---: |
| GetPlayerTokenReq | CLJNMLBEIHN | 4210 | 4210 |
| GetPlayerTokenRsp | IELLIPNEHJG | 322 | 6796 |
| PlayerLoginReq | NNNDIABJAHK | 7412 | 9286 |
| PlayerLoginRsp | OHMIGHGDCFA | 22719 | 27522 |
| PlayerDataNotify | CGLHFBHGAGO | 21169 | 26955 |
| AvatarDataNotify | NJLKJBEGHMF | 26021 | 5123 |
| PlayerEnterSceneNotify | FMPEKNIDLOP | 23590 | 4684 |
| EnterScenePeerNotify | CLDMEHFILOA | 20926 | 6031 |

例如 `GetPlayerTokenRsp.uid = 10`、`secret_key_seed = 13`、`retcode = 14`、`key_id = 326`；`PlayerLoginRsp.retcode = 2`；`PlayerEnterSceneNotify.scene_id = 4`、`pos = 15`、`scene_transaction = 1859`。这些编号来自原始 4.8 协议，未套用 4.7 或 5.0 编号。

本轮发现 issue 中引用的社区文件存在错误名称：`proto-easyread/GetPlayerTokenReq.proto` 把 CMDID 21228、只有一个消息字段的协议叫作登录请求；另一个文件把仅含三个 uint32 的 CMDID 2407 协议叫作登录响应。这里没有继承这些名称和它们的推测性字段映射。

## 如何取得与核对

已阅读 [Grasscutter issue #2559](https://github.com/Grasscutters/Grasscutter/issues/2559) 的全部 22 条评论。使用讨论中给出的 [Auscobe 原始 4.8 协议](https://github.com/Auscobe/Anime-Game-Proto-Archive/blob/37fe73cfb83e7636531c54513656be6c5c044b55/4.8.proto)，并对照本地 `J:\GI\Genshin-4.8.0-IL2CPP\dump.cs` 和对应 `libil2cpp.so`。

4,444 个顶层消息及 26 个嵌套消息全部在 dump 中找到对应定义；全部普通字段名、字段类型以及 oneof 的存储与分支编号一致。所有 3,019 个 CMDID 均由基类 `FKDGIOPAMDG` 的虚函数 slot 10 对应覆盖函数中的 `mov w0, #立即数; ret` 独立核对，与原始协议没有差异。不能将 Windows 地址直接用于 Android，输出中的 `arm64_rva` 专门来自本地 Android dump。

对照仓库内 3,870 个生成后的 Java 文件，提取其嵌入的真实描述符作为旧协议参考；另外使用固定提交的 `Kei-Luna/LunaGC_Proto_5.0.0`。先以枚举成员数值和名称作为锚点，再比较字段类型多重集合、oneof 和消息引用图，传播名称。跨版本的消息匹配不使用 CMDID 或字段号作为身份依据。

对于已匹配、且已知至少三个字段名及其编号全部相同的内部结构，额外要求重叠字段类型完全兼容，才复用保持不变的布局来恢复更多名称。所有这类证据保存在 `unchanged_layout_evidence`。`Vector.x/y/z` 另通过有原名的 `Vector3 FromProto(BNLPFBMPCMG protoVec)` 方法核对：ARM64 地址 `0x7B1AFBC` 将偏移 `0x1C/0x20/0x24` 返回到 `s0/s1/s2`。

原始 proto 把 `RET_FAIL=-1` 放在 `RET_SUCC=0` 前面，不符合 proto3 的首枚举项要求。本轮仅把已有的零值项移到首位，未修改枚举值。

校验包括：单文件编译、全部拆分文件编译、逐字段比较 12,812 个字段的类型与编号、比较 216 个枚举的数值、检查 88 个 oneof 分组，并对 4,470 个消息及全部 494 个 oneof 分支进行原始描述符与新描述符之间的序列化往返，结果全部通过。

## 复现与接入范围

在仓库根目录运行：

```powershell
python -X utf8 scripts/proto48/run.py
```

首次运行会在 `analysis/proto48/` 下准备 Python 依赖和固定的参考协议。这些缓存被 Git 忽略。本地输入默认使用当前工作区的 Android 4.8 dump 和 libil2cpp；只适用本次确切构建，不能把其中的原生地址用于其他版本。

可用 protoc 对 `split/` 中的文件生成 Java。`4.8.deobfuscated.proto` 是完整单文件入口，不能与拆分文件同时作为同一次编译的输入，否则会重复定义。

静态导出时没有替换服务器已有协议类或 `PacketOpcodes.java`。后续的登录修复已在 `net/proto48/LoginMessages.java` 接入四个登录消息使用的 4.8 字段，并校正三个登录 CMDID，见 [登录修复说明](../../docs/LOGIN_48_zh-CN.md)。上面的对照表保留了导出时的旧 CMDID，便于核对。

其他 Grasscutter 代码仍按旧协议调用字段和消息，且不少 4.8 字段名称未恢复。因此此结果尚不能直接覆盖全部 `src/generated` 并声称服务端可用。未识别的进场应答、资源和后续业务逻辑仍需继续适配，没有完成客户端实机进场验证。

原始协议 dump 的署名为 Hiro420 / CockRooms / KazusaLoader；本目录保留该来源信息。参考仓库及精确版本见 `source-manifest.json`。
