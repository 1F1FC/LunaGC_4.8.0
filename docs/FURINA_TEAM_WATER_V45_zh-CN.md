# 芙宁娜战技共享水面行走（v45）

本项只修改服务端 Java 与服务端能力协议转换，不修改客户端文件。
通过客户端已经拥有的 `Avatar_Furina_ElementalArt` 中两个移动 modifier，
让当前玩家队伍的其他角色在芙宁娜战技有效期间获得水面行走。
没有给其他角色安装芙宁娜的整套战技、伤害、召唤或产球能力。

## 生效与撤销

- 芙宁娜（10000089）成功释放元素战技（10892）时生效。
- 接收到 41089010 控制器创建时，以真实控制器刷新期限并记录实体。
- 控制器销毁、其实体消失、原生水面行走标记变为 0 或 30 秒到期时撤销。
- 切换队伍时同步新增角色；离开原场景后清除原场景会话，不向新场景发送旧实体编号。
- 战技成功通知晚于控制器创建时保留已确认的控制器编号。
- 原生每 0.5 秒检查产生的相同标记不会不断延长共享期限。

共享范围是释放战技的玩家当前队伍，不是其他联机玩家的队伍。
角色首次在水中时的浮出、脚步特效和实际移动表现需要游戏内复测。

## 原生依据

跨实体 modifier 的接收实体是队友，来源实体引用指向芙宁娜；使用来源角色原有能力的
embryo ID、`Default` override 和 modifier local ID。
`AbilityInvokeEntryHead` 的来源引用原先未被协议转换保留，v45 补齐旧字段 3 → 原生字段 9。

本地真实捕获 `recv_21548_UNKNOWN_1795180663166.bin` 的 `ElementAbility_Rock`，
以及 `recv_21127_UNKNOWN_1795180125268.bin` 的 `Dive_Team`，都支持这一引用方向。

客户端配置初始化 `ECIJFKLDIPB.BCOJFAIHFAA`（0x627FF34）收集 modifier 字典的键，
通过 `String.CompareOrdinal` 排序，再写入从 0 开始的 local ID。
比较委托 0xE6ECA70 解码为方法索引 2818、`CompareOrdinal`。
因此 `Furina_MoveOnWater_On` 为 5，`Furina_MoveOnWater_Off` 为 4；不能取 JSON 插入顺序。
证据为 `analysis/jar-build/v45-furina-modifier-order.asm` 和 `v45-furina-order-comparer.txt`。

On 的 `onAdded` 执行 `EnableAvatarMoveOnWater(enable=true)`，没有 `onRemoved`；
因此到期不仅移除 On，还执行原生 Off（默认 enable=false），随后移除 Off。
客户端的移动权限和脚步效果仍由已有客户端配置执行。

## 验证范围

`FurinaTeamWaterWalkTest` 使用真实本地 Furina 能力资源及独立 4.8 描述符，
检查全队接收对象、来源引用、原生 modifier ID、超时与销毁清理、重复事件、
控制器事件顺序、换场景及队员变更。
这些验证服务端编码与生命周期，不等于已经观察到客户端在水上行走；游戏内结果由用户复测。
