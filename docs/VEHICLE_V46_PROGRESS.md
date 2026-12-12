# v46 浪船实测问题排查进度

用户确认 v45 可以召唤和乘坐浪船，但船模型不可见，乘坐后长按跳跃键无法退出。
本轮只处理这两项实际客户端问题，不将创建成功或成员快照测试当成可见/可退出的验证。

## 当前状态

- 正在检查原生 SceneGadgetInfo/VehicleInfo 的客户端消费字段、上下船回复和长按跳跃退出请求。
- v45 已有 CreateVehicleReq/Rsp 映射与实体创建；本轮保留这些已确认有效的部分。
- 不重启服务端、不打包、不修改真实玩家数据库、不操作游戏窗口。
- 编译、客户端复测由主任务统一安排；本文件持续记录明确证据与剩余限制。

## 已确定的 v46 根因与修复

- 原生 `FJOIEIPCPGM.ADMPBHKNGHD` (`0x54F06C4`) 接收上船回复后，在 `0x54F0924` 与 `0x54F095C` 必须读取两个非空 Vector；缺失会进入空引用异常分支，无法完成上船事件与船成员状态更新。v45 两个字段均未发送。
- 解析器 `PGGLHMDKPMI.OCFDKLJPHAA` (`0x6FEC2FC`) 证明对象偏移 `+0x20` 对应 wire tag 4（旋转），`+0x28` 对应 tag 7（位置）。已让两个回复构造器发送船当前位置与旋转，并补齐运行时映射。
- `MonoVehicleOffBtn.Update` (`0x709FEBC`) 长按完成进入 `PDABLPPLBBN` (`0x70A010C`)，读取当前角色 `+0x15C` 船实体 ID 与 `+0x168` 座位，然后调用 `FJOIEIPCPGM.ALAGNJDCDCL` (`0x54EF8C0`) 发送 interact type 2 的同一上下船请求；没有另一种未处理的退出协议。
- 原生上船处理先写船 ID/座位，再读取缺失 Vector，随后才发布 UI/成员事件。这与“可以进入乘船但退出状态不完整”相符；仍继续检查模型初始化的独立条件，不把这一推断当作实机修复确认。
- 汇编证据已保存到 `analysis/jar-build/v46-vehicle-native-evidence.txt`。

## 载具类型字段（第二个已确定遗漏）

- `VehicleInteractRsp` 的 `EMFBCICBNKK` / native tag 3 与 `CurVehicleInfo` 的同名字段，写入当前角色 `BKGPPFKAJGH` / 偏移 `+0x154`。
- 原生枚举 `MGABBIIEIFD` 明确为 None=0、Ship=1、Skiff=2、Sorush=3；客户端 `ONINMEEIAOO.BFBIFJLABNI` (`0x7CD6F3C`) 在类型 2 使用 `Vehicle_Skiff` 操作模式（13），类型 3 使用 Sorush 操作模式（37）。旧回复没有该字段，始终为 0。
- 已添加 `ConfigVehicle` 来读取实际 `ConfigGadget.vehicle.vehicleType`，`EntityVehicle.getVehicleTypeId()` 从资源返回对应类型，两个上下船回复均设置该类型；运行时 legacy tag 10 -> native tag 3。浪船资源实际值为 Skiff，因此发送 2。
- 原生长按退出完整证据保存到 `analysis/jar-build/v46-vehicle-off-native.txt`。

## 回归验证状态

- `WaveriderProtocolTest` 已从 11 项增至 15 项，增加实际 native pos/rot 消息存在性（包括全零 Vector）和真实退出请求路由→成员移除→体力管理器船 ID 清零。上船回复同时断言 native tag 3=2。
- 本子任务尚未运行 Gradle，已通知主任务在统一测试中验证。
- 以上为已确认的上船状态初始化缺陷；缺少实机原始包，尚未独立证明“模型在上船前不可见”的根因，不能把协议单测视为模型渲染通过。
- 已核实 SceneGadgetInfo `+0x78` 是 oneof discriminator，VehicleInfo 对应 46，不能将其当作需设置为 54 的 gadget type。EntityClientData 在 `0x54FB018` 有明确空值分支，未盲目增加值。

- 第 15 项测试直接解析实际 Skiff 资源，校验 Skiff 类型 2、buff 配置 600201、生命值 10000、native gadget_id 45001001、VehicleInfo 存在性、出生位置/旋转；这些只能证明服务端快照条件，不能替代客户端渲染实测。
