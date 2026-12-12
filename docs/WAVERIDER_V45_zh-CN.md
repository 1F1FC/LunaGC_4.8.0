# 浪船锚点召唤修复（v45）

## 已确认的问题

4.8 请求 `LBIDCMLHNJF`（CMD 5260）本来会送出实际船只编号和锚点编号，
但旧 `runtime.json` 的 `CreateVehicleReq` 仅映射朝向和坐标。
服务端反序列化后 `vehicle_id`、`scene_point_id` 都变成 0，无法创建正确浪船。
此外，原有 `CreateVehicleRsp` 没有 4.8 规则，响应会被 `Protocol48.outbound` 丢弃。

本次补齐的映射如下，全部来自现有原始描述符 `analysis/proto48/raw.pb`：

| 消息 | 原始类型／命令号 | 4.8 字段 | 现有 Java 字段 |
| --- | --- | --- | --- |
| CreateVehicleReq | LBIDCMLHNJF / 5260 | vehicle_id 1 | 11 |
| CreateVehicleReq | LBIDCMLHNJF / 5260 | scene_point_id 12 | 4 |
| CreateVehicleReq | LBIDCMLHNJF / 5260 | rot 4、pos 15 | 5、10 |
| CreateVehicleRsp | IMCFMAHIEEF / 4903 | vehicle_id 3 | 9 |
| CreateVehicleRsp | IMCFMAHIEEF / 4903 | entity_id 4 | 11 |
| CreateVehicleRsp | IMCFMAHIEEF / 4903 | retcode 12 | 2 |

`PDOEMDGIGEE` 只出现在上述一对请求／响应里，是船只编号。
响应的 `CAAPJDDGNEM` 是其他实体消息共用的 entity_id 字段。
客户端原生方法 `IMCFMAHIEEF.EMJABDBCGLN`（0x4AFC450）返回 0x1327，即 4903；
`KDOCBHOOPDC.BLPCKCNHNLL`（0x440B194）接收此响应并检查对象 +0x24 的返回码。
原生反汇编保存于 `analysis/jar-build/v45-vehicle-rsp-getters.asm` 和 `v45-vehicle-receiver.asm`。

## 其他修正

- 创建前检查实际 GadgetData 中的 Vehicle 类型及有限坐标；失败发送错误响应，不删除已有船。
- 同一玩家重复召唤会替换当前场景内原有的同类船，其他玩家的船不受影响。
- `EntityVehicle.initAbilities` 不再直接抛出未实现异常；按配置加载船只能力，重复调用保持幂等。
- 船只实体快照补上成员列表，重发实体时保留乘员信息。
- 上下船响应补上船只配置编号，重复上船不重复添加乘员；离船按玩家编号移除。
- 无效船只交互返回失败，不会提前改变玩家体力管理器里的乘船状态。
- 新增 `[Vehicle]` 日志，记录玩家、场景、锚点和实际船只编号。

沿用已有的上下船与体力逻辑，不修改真实玩家数据库，不重启在线服务器。

## 验证

`WaveriderProtocolTest` 使用单独归档的原始 4.8 描述符，
通过真实 `GameServerPacketHandler` 路由请求，调用真实创建构造函数与 `Scene.addEntity`，
检查场景实体、原生创建响应和实体出现包。
同时覆盖重复召唤、其他玩家船、无效 GadgetData、非有限坐标、乘员快照、能力初始化，
并遍历 `resources/BinOutput/Scene/Point/scene3_point.json` 中全部实际浪船锚点。

客户端实测仍需在更新服务器后检查：召唤成功提示、船只出现、上下船、驶离锚点、重新召唤。
