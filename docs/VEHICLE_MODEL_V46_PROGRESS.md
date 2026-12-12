# v46 浪船模型独立只读核查

本文件由雀雀球子任务按主任务要求补充，未修改浪船代理的 Java、runtime 映射或资源，未操作游戏窗口，也未把服务端编码单测视为客户端显示验证。

## 已核实的资源与实体条件

- 运行资源 `resources/ExcelBinOutput/GadgetExcelConfigData.json` 的 45001001 与本地 4.8 源 `J:/GI/ExcelBinOutput/GadgetExcelConfigData.json` 一致：`jsonName=Skiff_Normal_01`，`type=Vehicle`，`prefabPathHash=11341544069131510008`，`controllerPathHash=13258718716816840155`，`lodPatternName=Gadget_Vehicle_Skiff`。运行资源的中文交互文字 hash 与源不同，但不影响模型路径，不据此改动。
- 运行 `ConfigGadget_Vehicle_Skiff.json` 的 `Skiff_Normal_01.hasModel=true`，vehicleType=Skiff、maxSeatCount=1、serverBuffId=600201。combat HP=10000。没有发现把 `hasModel` 关掉或缺 prefab hash 的资源问题。
- `EntityVehicle.toProto()` 使用 SceneEntityInfo gadget 类型、gadgetId45001001、lifeState1、MotionInfo.pos/rot、VehicleInfo.ownerUid/curStamina/memberList、EntityAuthorityInfo。当前映射保持 SceneGadgetInfo VehicleInfo tag46，不是 gadgetType54。类型2及上下船非空Vector问题由浪船代理另行修复。
- 创建时位置和旋转来自 CreateVehicleReq，`Position` clone 后原样进入 MotionInfo 与 authority bornPos。没有看见服务端自行把请求 y 改成0或把船位放到角色头顶的逻辑。但未获得此次真实玩家原始请求/出站包，无法证明具体出生 y 与水面高度正确。
- 真实4.8 scene3 point323 `bornPointList` 的 y=200.164413，点514 y=200.054596；服务器不应擅自按0海拔替换。点514的 `isModelHidden=true` 是锚点配置；不能据此把45001001的船模型判为隐藏，或把所有锚点改成可见。

## 原生模型创建链

证据文件：

- `analysis/jar-build/v46-vehicle-model-native.asm`
- `analysis/jar-build/v46-vehicle-model-spawn.asm`
- `analysis/jar-build/v46-vehicle-model-factory.asm`
- `analysis/jar-build/v46-vehicle-model-loader.asm`
- `analysis/jar-build/v46-vehicle-ability-init-native.asm`

普通新建路径 `FJOIEIPCPGM.EEFMLFGNHLN` 在0x54fc898调用 `FJCLKALFPMG`（0x54f7448），后者读取 MotionInfo 的两个非空Vector，并经 `BKGMPPABHKG`（0x54f7e7c）调用 `KLBHINDEGKH.ACBNPPEPIDN`（0x50d63ac）创建普通gadget。factory在0x50d69b8按gadget ID取本地GadgetExcel，普通分支0x50d726c选该配置+0x18的prefab path hash，0x50d7274读hash，0x50d742c将其传给模型加载器 `NDPAGDNNBEP`（0x50d320c）。后者0x50d3338调实体模型创建虚函数。

`HFBGJDNLIAO`（GadgetExcel基类）+0x18为模型asset hash，EFALBBOAMBO继承它。此模型路径由客户端自身gadget配置按ID选择；SceneGadgetInfo没有单独覆盖prefab路径的字段，不能通过伪造一个猜测的modelId来修复。

新建分支在模型factory之后0x54fc910才向实体发布 authority/ability 同步数据，0x54fc958调用 `MNBIMAFDDOE` 完成附加初始化。本轮检查的模型选取与加载入口没有发现以 owner buff600201或服务器发送非空abilityControlBlock作为取prefab hash的前置条件。空 `AbilitySyncStateInfo` 是否影响后续动作仍可单独核查，但不能将其直接定为船模型不可见根因。

## Skiff能力与600201检查

`Skiff_Normal_01` 引用的9个能力已全部逐项扫描，包括 `Vehicle_Skiff_Normal_01`、`SkiffStatue_WithOutAvatar`、`SkiffStatue_WithAvatar` 等；未发现 SetRenderer/HideModel/Invisible/Visibility 类型的隐藏本体动作。WithOutAvatar只加 DenyLockOn/IsGhostToEnemy并移除灯光handler；WithAvatar调整这些状态及夜间Light动画参数，不控制整船renderer显示。

`BuffExcelConfigData.json` 的600201是 `SERVER_BUFF_TEAM`，对应 `Vehicle_Skiff_Normal_ServerBuff_Handler` / `SERVER_Skiff_Normal_AvatarStatue_Handler`。其onAdded为队伍角色加DenyLockOn/Invincible/IsGhostToEnemy/LockHP，向Vehicle施加GrandHandler；GrandHandler触发WithAvatar、设置AvatarIn全局值。onRemoved触发WithOutAvatar并复位全局值。没有发现「先隐藏船，等600201初始化后再显示本体」的资源动作。未将省略600201等同于模型不可见。

## 第二次复核：实际spawn编码与必需字段

此次按主任务要求，仅复核当前生产源码和runtime映射及原生消费者，不重复模型资源扫描，不修改任何生产文件、不重新编译。映射审计机器记录：`analysis/jar-build/v46-vehicle-spawn-field-audit.json`。

### 出站链路及已明确字段

`PacketCreateVehicleRsp` 调 `Scene.addEntity`，后者广播 `PacketSceneEntityAppearNotify(entity)`，实际实体取 `EntityVehicle.toProto()`。`Protocol48.outbound(BasePacket)` 按运行 `runtime.json` 递归转码，原生通知为opcode21014，`SceneEntityAppearNotify` 的 legacy实体列表13转native8，appearType10转native4。没有在此链路另外换成普通EntityGadget或吞掉VehicleInfo。

| 内容 | 当前服务端写入/默认 | native 4.8 |
|---|---|---|
| entity type | GADGET=4 | SceneEntityInfo tag1，原生枚举也明确GADGET=4 |
| entity ID | World.nextEntityId的GADGET高字节4 | SceneEntityInfo tag2 |
| motion pos/rot/speed | 三个Vector消息 | SceneEntityInfo4 / MotionInfo1、2、3 |
| lifeState | 1 | SceneEntityInfo tag7 |
| gadget | 45001001 | SceneEntityInfo13 / SceneGadgetInfo1 |
| authority peer | owner.peerId | SceneGadgetInfo tag9；不是tag6 |
| enable interact | true | SceneGadgetInfo tag10 |
| vehicle payload | 非空VehicleInfo | SceneGadgetInfo oneof tag46 |
| vehicle owner | 实际玩家UID | VehicleInfo tag2 uint32 |
| stamina | 240.0 | VehicleInfo tag3 fixed32/float，映射wire5正确 |
| members | 初召唤时空；上船后真实成员 | VehicleInfo tag1 repeated message |
| propOwnerEntityId | 未设置，默认0 | **SceneGadgetInfo tag22**；tag21是mark_flag，不要混淆 |
| ordinary ownerEntityId | 未设置，默认0 | SceneGadgetInfo tag4，和VehicleInfo.ownerUID不同 |

所有实际写入字段在runtime的对应规则都存在，wire种类与原生descriptor一致；不会因缺少规则或wire不符而被 `Protocol48.translate` skip。VehicleInfo46递归处理后仍含ownerUID2和float3，因此不会变成空oneof。即使空的authority子消息，translate的长度0返回值仍由父消息writeByteArray写出，未隐式删除消息presence。

### 原生消费的独立核对

- `FJOIEIPCPGM.EKOAGECHOFG` 在 **0x54fab18** 从 SceneGadgetInfo对象+0x70（native tag1，`JENLNFDCGFL`）读取gadgetId，**0x54fab20** 写到实体元数据+0x118。`EPDFDHEEDPD.BEAHLGAFJOL` 的0x39058e0读同一+0x118，并在0x39058fc调用GadgetExcel查找。故当前tag1=45001001确实进入模型配置ID查找，不只是测试代码把同一tag自证为gadgetId。证据 `v46-vehicle-gadget-excel-init.asm` 与 `v46-vehicle-model-native.asm`。
- oneof分发在 **0x55000f4** 转 `EPDFDHEEDPD.BFBIFJLABNI(MEONDDEHPNF)`，后者0x3904134读VehicleInfo+0x28（tag2 ownerUID），0x3904140存实体+0xf0；0x3904148读+0x2c（tag3 float stamina），0x3904154存实体+0x150。类型、偏移与wire规则一致。证据 `v46-vehicle-snapshot-consumer.asm`。
- 空成员表不是缺少必需Vector那种null问题：`MEONDDEHPNF..ctor` 在 **0x6bdee04** 已初始化对象+0x20集合，因此不发送repeated member条目仍有非空空集合；`BFBIFJLABNI`按集合count循环，零人可正常返回。证据 `v46-vehicle-info-constructor.asm`。
- `propOwnerEntityId`的真实位置是tag22（`JMFKOGIAKBJ`、+0x90），不是oneof discriminator+0x78、也不是mark flag21（+0x80）。普通 `EntityGadget.toProto()` 同样不设置tag22；仅有实际owner实体时设置tag4。已检查的原生模型ID查找/模型factory入口没有发现以非零tag22作为载具显示的前置条件。不能把玩家UID或gadgetId填到一个实体ID字段来碰运气。
- 普通gadget多出的EntityClientData19为空消息；原生此前已见空值分支。groupId/configId/gadgetState等用于脚本配置的值，普通gadget按已有元数据写入，召唤船缺省0。当前没有原生证据表明必须伪造group/config或任意gadget_type=54才能加载Skiff模型；模型factory仍按真实45001001的本地GadgetExcel取prefab。

### 本次结论

未发现这条实际spawn出站链的gadgetId、authorityPeer、propOwnerEntityId或VehicleInfo存在已确认的4.8字段错位/被转码丢弃，也未得到一个可安全新增的必需字段。当前无可信的新编码根因可交生产修改。既有WaveriderProtocolTest的实际router/SceneEntityAppear编码断言是服务端证据；本次没有运行游戏客户端、没有捕获此次玩家的真实入站/出站原始包，不能从这些断言宣布模型渲染成功。

## 结论与限制

已排除可从当前服务端文件直接确认的 `hasModel=false`、错误/缺失gadgetId、缺prefab hash、把anchor隐藏标志误当船模型标志、Skiff引用能力主动隐藏整船等解释。尚未找到模型不可见的独立确定根因，未擅自增加未知协议字段、重复填ability embryo或替换客户端model资源。下一次实机应保留实际CreateVehicleReq、SceneEntityAppearNotify及客户端模型加载错误，才能判断是实际出生位置、模型资源加载失败还是后续renderer状态问题。当前不能宣称浪船模型显示已通过验证。
