# v46 本机 PC 4.8 活动点资源取证

## 范围

- 只读取本机客户端 `J:/GI/4.8/GenshinImpact_Data/StreamingAssets/AssetBundles/blocks`，不修改客户端、不操作游戏 UI。
- 优先创建 MiHoYoBinData / MonoBehaviour / TextAsset 目录，再精确导出活动点和组资源到 `analysis/jar-build/v46-client-points`。不导出纹理或模型。
- `4801/4802` 是 `GeneralMarkData.iconType`，图标名分别为 `MarkFairyTalesCombatDungeonEntry` / `MarkFairyTalesFlyppyHatEntry`，不能作为 pointID；真实 markID 在对象 `+0x1C`。
- 根目录 `StreamingAssets/20527480.blk` 已证实是空目录，不再处理。

## 进度

- 已读取 AnimeStudio CLI 实际参数，准备验证类型筛选是否应用于 AssetMap，然后扫描客户端块。
- 单块 `blocks/00/00007954.blk` 已由主任务验证可解析 149 项资源。

## 当前输出（2026-11-22）

- 全部 1184 块的类型过滤目录已完成：`analysis/jar-build/v46-client-points/v46-client-data-assets.json`，共 910549 项，其中 MonoBehaviour 759246、MiHoYoBinData 137939、TextAsset 13364。仅目录，没有导出模型/纹理。
- 根据本机 `data_versions_streaming` 精确分离 515 个设计块，全部存在，总计 514406092 字节。工作目录 `data-blocks/` 是同卷硬链接，清单 `data-blocks-manifest.json` 保留原始路径。未改客户端文件内容。
- 设计块目录 `v46-design-data-assets.json`：132915 个 MiHoYoBinData，名称全为 32 位哈希；不能用 scene100/活动明文名称直接查目录。
- 已调用 AnimeStudio DLL 直接读取设计数据，不依赖 GameManager 的 CNKeys 写入。扫描脚本 `analysis/jar-build/v46-client-data-scan.ps1`。
- 设计 BinData 内容为 **XOR 0x9A 后的自定义二进制序列化**，不是 JSON；Lua 部分是未 XOR 的 Lua 5.3 字节码。已找到 XOR key，解码可看见 Activity/FairyTales 等明文字符串，但尚未完成二进制对象还原。
- 已扫描全部 132915 项内容，仅导出匹配 FairyTales / point 特征的 3143 项（约 64MB）到 `selected/*.bin`，来源/offset/pathID/XOR key/匹配原因在 `selected-data-manifest.json`；日志 `selected-data-scan.log`。
- 当前最具体阻碍：没有真实路径到 32 位资源 hash 的索引，也尚无该二进制序列化到 JSON 的解析器。常见 CRC/FNV/BKDR/xxhash 路径候选未命中，记录 `hash-probe.json`、`xxhash-probe.json`，不据此认定资源缺失。
- 全目录另发现 5024 个设计清单以外 MiHoYoBinData，集中于 20 个块；已全部读取内容，仅 1 个 FairyTales/FlyppyHat 命中为特效名称表，无点坐标；清单 `extra-bindata-assets.json`，结果 `extra-selected-data-manifest.json`。
- 主任务新证据已接收：TransPoint `ActivityFairyTalesCombat=46` 决定 icon4801；另一点类型 `FairyTalesFlyppyHatEntry=4802` 决定 icon4802；真实 scene 未确认，不假定 scene100。

## 已验证帽子活动 NPC 的真实位置

- 原始本机块：`J:/GI/4.8/GenshinImpact_Data/StreamingAssets/AssetBundles/blocks/00/35323818.blk`，offset 0、PathID 8183、资产 hash `4de0cb25`，1101 字节、未 XOR 的 Lua 5.3 自定义头字节码。
- 导出原始内容 `selected/4de0cb25.bin`，常量与指令解析 `selected/4de0cb25.lua53.json`，简单表初始化指令求值 `selected/4de0cb25.lua53.table.json`。解析器为 `analysis/jar-build/v46-lua53-inspect.py`；文件整体恰好消费 1101 字节。
- 还原配置明确：NpcId 30603、Alias Npc30603、bornConfigId 483060300、sceneId **100**、dummypoint.pos **(304.8419,444.5042,128.2442)**、rot **(0,184.0459,0)**，任务条件为 7907201 Finished，顶标 `UI_NPCTopIcon_FairyTales_FlyppyHat`。
- 独立资产 `861e2b35` 含交互 UI `open_activity_FlyppyHatLevelSelectPage` 与 NpcId 30603，支持该 NPC 属于帽子活动。
- 此为 NPC 点，不等同于 markID/ConfigScenePoint；没有把 NPC 坐标假装成已经证明的活动传送点。

## 六组 Lua 数值常量扫描

- 已按主任务给定六组 `610002018,610002005,610002004,610003030,610001089,610001090` 的 little-endian int64 与 double 字节形式扫描全部 132915 个设计 BinData，均无命中。日志 `group-data-scan.log`，结果 `groups-selected-data-manifest.json`。
- 设计 BinData 中没有 ASCII point 字段名并不证明资源不存在：此库为字段位图的二进制序列化，客户端 `HHJJPMIOKFD` 消费顺序已见于 `analysis/jar-build/v46-point-bindata-consumer.asm`。

## 后续确定成果与当前 parser 边界

- 同批 Npc306xx 内容扫描完成 132915 项，命中 34 项 Lua，保守求值恢复 15 个顶层表；已恢复 Npc30601 至 Npc30606 的真实场景/位置。汇总 `npc306xx-verified-positions.json`，保留来源资产、出生配置号、任务条件和完整表。
- NPC30604：scene100，pos(-102.5361,507.4565,-844.5618)，rotY318.7861，bornConfigId483060400，条件7907301 Finished。
- NPC30605：scene100，pos(71.78876,424.044,-676.4916)，rotY277.9999，bornConfigId483060500，条件7907401 Finished。
- NPC30606：scene100，pos(140.5138,402.7809,38.87911)，rotY252.9713，bornConfigId483060600，条件7907101 Finished。
- NPC30601/30602 在 scene3；不要因为 NPC 编号相邻将其搬到 scene100。以上均为真实 NPC routine，不能直接充当 ConfigScenePoint 的 pointID。
- NPC30603 原始块与本机 data_versions_streaming 的 MD5 完全一致（88df581b60a874ae9facdd5622b1e7b7），原始导出和还原表 SHA256 在 `npc30603-integrity.json`。
- **当前 parser 状态**：Lua5.3 chunk/常量/指令/嵌套函数可完整读并检查消费长度；仅对已识别的 require/table 初始化指令保守求值，未知 opcode 不生成猜测表。BinData 仅实现 XOR0x9A与内容筛选，尚未实现 typed object decoder。
- 已原生定位无符号整数 primitive：DAIEDAEJJJF.HHJJPMIOKFD(uint)@0x72A296C -> value reader@0x72D0E88，按最高位连续读取字节 -> HBHAMOBJGLP.AMAOJDDGAHN@0x84145F8；这是 ULEB128，不是固定 LE32。`v46-binary-value-reader.asm` 保留证据。
- 按主任务最新要求，六组编号已补 LE32/ULEB128/ZigZagULEB128 与旧 LE64/double 的 SIMD 方式扫描，正在进行；日志 `group-u32-varint-scan.log`，结果输出 `groups-selected-data-manifest.json`，记录命中编码和 byte offset。

## 2026-11-22 01:12 ULEB128 六组命中

- 扫描全部设计数据完成，六组均出现，均为 ULEB128；共命中五个真实 BinData：50df98cc(2771字节)、294e5626(229)、428e5e66(14919)、c79e0e44(167763)、0b60524d(22507)。来源和offset在 groups-selected-data-manifest.json，附近hex在 group-hit-contexts.json。
- c79e0e44 中三个战斗/漂流组前方可见 scene100 字节；尚未完成 schema 解码，不将附近任意数值当作坐标。0b60524d 含 Current/CapsuleMachine 图标字符串与组号。

## 2026-11-22 01:37 本机真实 scene100 点 25 / 27 已完整解码交付

- 真实 scene100_point 是 `selected/84ab819d.bin`（2942 字节）：本机 `blocks/00/24230448.blk`、PathID30339、offset0、XOR0x9A。八个既有 scene100 点与坐标精确对应；前一个 PathID30338 对应 scene10，根对象 points 字典为27条。
- 只读取证输出：`analysis/jar-build/v46-client-points/scene100-points25-27-config.json`；逐字段字节offset、hex、值和原生schema证据：`scene100-points25-27-proof.json`；可复现保守解码器：`analysis/jar-build/v46-decode-activity-points.py`。
- 解码器严格检查两条 key / subtype / 各级mask / enum值及消费长度：点25为871–1015共144字节，点27为1067–1109共42字节，均完整消费，无剩余字节，无宽松回退。
- 点25：序列化 subtype14，原生类 `OBNCAOFGNFA : FHLOCBMFNKA : BLOIKBCNDIM`；gadgetId70950059、area701、cutscene531002、size(5,5,5)、mapVisibility OnUnlocked、titleTextID UI_STC_Intee_ActivityTale01、inteeIcon UI_Icon_Intee_FairyTales_Combat。pos(141.95350646972656,403.8218078613281,43.63412857055664)，rotY213.7436065673828；tranPos(139.58473205566406,403.00347900390625,40.150367736816406)，tranRot(-0.00009222037624567747,33.509674072265625,-0.000004507472567638615)。
- 点25 dungeonType46有原生消费证据，**不只依赖UI字符串**：OBNCAOFGNFA reader@0x54A77C4 的mask4918 bit8在0x54A79E4–0x54A79FC调用enum reader写入object+0xC4，dump字段类型JKPAHCNAHCI；该enum含ActivityFairyTalesCombat46。原始byte5c经signed enum ZigZag得到46。
- 点27：序列化 subtype8，原生类 `OFNBPMPOKEB : BLOIKBCNDIM`；gadgetId70010001、area701、pos(305.489013671875,444.50421142578125,127.1603012084961)，tranPos(305.489013671875,444.5042419433594,127.16027069091797)；rot/tranRot未在原始记录出现，不虚构旋转。
- 点27 npcType4802有原生消费证据：OFNBPMPOKEB reader@0x7BBBE98 的byte mask1 bit0在0x7BBBEE0–0x7BBBEF8调用enum reader写入object+0x60，dump字段类型LIHLFMOCBOB；该enum含FairyTalesFlyppyHatEntry4802。原始844b为ULEB9604，经ZigZag为4802。
- 通用enum reader@0x8DAAA30的signed int分支0x8DAAC10调用int reader0x72A4008；这解释46/4802的双倍ULEB表示。base Vector3为bitmask+原始LEfloat。
- 语义未证实的点25子类bool+0xDD / +0xDC均为true，保留在proof而不猜字段名；DKEEMCFGJDP空对象同样保留原生字段offset。config保留Android dump原生$type类名，根任务按现有服务端约定整合；服务端不需要的字段不强行映射。
- 按根任务最新要求，未继续推测26 / 28 / 29 / 30的门口或目标语义，未修改production res、客户端、DB、启动脚本或JAR。五个groupID命中资产已由根任务辨认为Excel配置，不用作坐标来源。
- 已交付给根任务；本分支冻结，可直接运行上述parser复核。
