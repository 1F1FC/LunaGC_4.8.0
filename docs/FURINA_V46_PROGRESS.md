# 芙宁娜全队水面行走 v46 进度

更新日期：2026-11-22。

## 已确认

- 用户实测 v45 巧像设置已正常，保留其实现。
- v45 芙宁娜战技识别成功，日志显示向 9 名队友下发，但实机全部不能水面行走。
- 当前实现仅把来源芙宁娜能力的 On/Off modifier 发给队友；ordinal local ID 为 On=5、Off=4，来源 head 原生字段 9。
- 已有单元测试仅验证服务端编码与生命周期，不代表客户端执行成功。

## 当前排查

只读追踪原生 modifier 接收、能力来源和权威条件，验证跨实体 parent、instanced 编号、AbilitySync 与落地条件。允许修正 FurinaTeamWaterWalk、AbilityManager、相关能力 handler 和测试；如需修改全局协议规则先通知其他代理。

## 约束

- 仅修改服务端及服务端 res，不改客户端文件。
- 不改已成功的 Bird、玩具路径，不修改波浪船。
- 不操作游戏窗口、不重启、不编译打包；由主代理整合编译，用户实机复测。

## 尚未完成

已确定编号、来源owner和state-sync不执行onAdded三处问题。v46服务端修正及17项fixture回归已落盘，待主代理统一测试；尚未声称实机修复。

## 已定位并修正的 v45 错误

- 原生 `OLKLGDHCFLO.KJNDOBPBNDH` (0x38a58dc) 在 0x38a5970 读取 head+0x20，即 raw 字段1 `DBCLLHJLEJA`，作为 modifier config local ID；不是 body 字段4。
- `JOIEOCNIGNK` (0x38a73b4) 在 0x38a7534 用该值索引 ordinal modifier 列表。v45 head 未设置该字段，客户端选 index0=`Furina_ElementalArt_CreatePartner`，无法选 On5。
- Java emit 现为 On/Off 都显式设置 `head.modifier_config_local_id`；协议桥补旧13→原生1。父代理已批准全局映射修改。
- 回归增加独立原生描述符检查：旧包选0，新包选On5；超时清理选Off4。未运行Gradle/编译。
- 证据：`analysis/jar-build/v46-furina-modifier-receive.asm`、`v46-furina-modifier-parent.asm`。
- 下一步继续跟踪 onAdded → EnableAvatarMoveOnWater 的实际执行条件；尚不宣称实机已修复。

## 第二根因与临时父能力方案

- 原生动作 `PCFJFBAPPJF.JOIMEIPIDOO` (0x4d7a110) → `IKEKPDJPOGK.DPDCCJOJGFB` (0x5d2dd48)。后者在0x5d2ddc4读取**来源能力**owner组件，0x5d2de4c设置VCAnimatorMove底层水面行走flag(+0x64f)，因此v45跨实体parent仍只修改来源芙宁娜。
- `OJJFCHMKOAI.FBAGBFFJIJF` (0x6487b8c) 用相同虚方法取owner实体；`FIOAKGJFKEL` (0x6489be0)返回能力+0x58，即owner组件。
- 缺失parent不创建runtime能力：JOIE仅取配置，NPLO.CKO(0x3db0054)保存null来源；`BJPMLEGPLMF`在0x52fb618跳过来源为null的动作，不能用无parent捷径。
- 原生MetaAddAbility消费 `OPGGMEABAME` (0x38a619c) 调用base HEJPFLJBOMO，创建队友自己的父能力，不立即运行onAdded；`NPBJGJBIHAO`→`JLJKNPALDNJ`只入plugin+0x188待处理列表。
- 原生MetaRemoveAbility消费 `NFIMAPKPAPE` (0x38a63fc) 读取head原生14(ability id)卸载。`GCIDJMLKOJK`→`CMBPAHNHIJN`→`MAPJCLMMLHO` (0x5d271cc)从同一+0x188队列删除能力。
- 实现已改为同一Notify四条有序entry：`[AddAbility(13) → CommandModifier(2) Add On5 → CommandModifier(2) Remove On5 → RemoveAbility(14)]`。到期同样执行Off4。两种原生modifier均无onRemoved，先移除modifier不会关闭已设置的movement flag；不用未知客户端modifier实例ID。
- 新bool中+0x54来自IsModifierMuteRemote；+0x56是duration=0比较结果，接收端只用于计时管理；不能修复来源owner。
- 已保存 `v46-furina-native-water-action.asm`、`v46-furina-addability-receive.asm`、`v46-furina-ability-register.asm`、`v46-furina-remove-consumer.asm`、`v46-furina-remove-queue.asm` 等证据。

## 第三根因与最终服务端实现

- `MetaModifierChange(1)` 的KJND仅同步modifier状态，不调用onAdded动作；`MetaCommandModifierChangeRequest(2)` 的MFPL→AOEAB→IIHG在0x5d10338同步调用HKOH执行modifier的onAdded（证据`v46-furina-command-apply.asm`）。因此不能只改head后继续发arg1。
- Command2删除走JCC(0x38aa734)，匹配source实体(+0x98)、source ability实例(+0x68→+0x6c)、config localID(+0x58→+0x114)三者，随后IMLBCIOMJFC同步移除（证据`v46-furina-command-remove.asm`）。
- `[Add/CommandAdd/CommandRemove/RemoveParent]`同包，明确先删On/Off modifier，再删临时parent；parent的默认onAdded/mixins仍在+0x188待初始化队列时就由MAPJCLMMLHO移除，避免两个默认handler和战技mixins残留。
-临时abilityID取当前avatar embryo ID、服务端实例数量、已观察客户端head实际ID及AddAbility实际ID的最大值+1；记录已用临时ID，后续递增，不用32768或caster编号。scene变化清空观察表，避免旧实体ID重用。Native插件用uint→index字典管理来源能力，MHMGIFJHFID(0x6487a80)推进本地next ID为显式ID+1，未发现32768高位语义。
- 若接收者已拥有原生Furina能力，使用其**自身**能力ID，且不Add/Remove该既有能力。正常其他角色使用同包短暂parent。
- `AbilityManager.onAbilityInvoke`先观察实际ID，并过滤这些已卸载临时实例的客户端回流，避免当作服务端战斗技能解释。
- Native水行动作有实体准备/authority gate；tick检测当前角色变化后重发当前角色的On pulse。`HandlerChangeAvatarReq`在完成切人和发ChangeAvatarRsp之后立即调用tick，避免等待下一秒Player tick。
- 17项`FurinaTeamWaterWalkTest`使用独立scene-4.8.pb，检查四条entry的原生13/2/2/14顺序、队友自有owner/ID、On5/Off4、无onRemoved、观察高水位、切人重应用、既有能力不卸载及原生命周期。未运行Gradle、未编译、未重启、未操作游戏。
- 根据主代理复核补充待Off表：到期时对后台队友发Off后，保留待Off；主效果clear后tick仍先处理当前角色的待Off，下一次切回再次执行Off4。新一轮On会取消旧待Off。加了“启用→切后台→到期→切回”的独立fixture测试。
- ID观察仅接受当前玩家activeTeam avatar的来源与AddAbility，不为gadget/monster建键；scene变化清全部旧记录，离队实体在最终Off清理后不再保留ID键。helper在AbilityManager里是单实例lazy缓存，并非每包新建。
- 当前生产文件和17项fixture已完成，冻结供主代理统一测试。

## 本代理修改文件（可供主代理整合）

- 主任务统一回归时发现通用 AbilityPayload fixture 在队伍尚未初始化时也会调用观察入口；现已在 `observeInvocation` 的入口跳过未初始化队伍，避免可选的水行动作阻断通用技能处理。保留原 AbilityPayload 回归检查，不删除或放宽失败断言；重新执行完整选定测试。

- `src/main/java/emu/grasscutter/game/ability/FurinaTeamWaterWalk.java`
- `src/main/java/emu/grasscutter/game/ability/AbilityManager.java`（onAbilityInvoke入口一行）
- `src/main/java/emu/grasscutter/server/packet/recv/HandlerChangeAvatarReq.java`（切人后tick一行）
- `protocol/4.8/runtime-overrides.json`、`src/main/resources/proto48/runtime.json`（head旧13→原生1）
- `src/test/java/io/grasscutter/protocol48/FurinaTeamWaterWalkTest.java`
- 本进度文档和analysis/jar-build/v46-furina-*只读证据。
