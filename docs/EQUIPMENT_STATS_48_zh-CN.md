# 4.8 装备属性同步修复（v16）

装备可以更换，但角色面板攻击力等数值不变。v14 恢复了装备更换请求和装备通知，
服务端也已调用属性重算；缺失的 `AvatarFightPropNotify` 和
`AvatarFightPropUpdateNotify` 映射让重算结果未能发送到 4.8 客户端。

v16 补齐这两条属性通知，沿用现有属性计算、更换、互换和卸下流程。
武器基础攻击力、等级成长、突破和常驻属性加成，以及圣遗物主词条、副词条、
常驻套装加成，都通过角色属性通知更新。该变更不代表所有条件触发战斗特效均已验证。

| 消息 | 原始 4.8 类型 | CMD | 字段 |
| --- | --- | --- | --- |
| AvatarFightPropNotify | CCEDEEPOMIE | 28553 | avatar_guid=12，fight_prop_map=13 |
| AvatarFightPropUpdateNotify | MBGLLGNGMAH | 26090 | avatar_guid=9，fight_prop_map=11 |

不能只根据两条消息相似的字段结构判断其用途。已核对本地客户端处理路径：
`PCBGKACPOHP.CPEKKDPONHJ`（RVA 0x3B8454C）在写入属性前清除已有值，
处理 `CCEDEEPOMIE` 并发送资料界面通知 0x103；
`PCBGKACPOHP.KMBLFAKIGNA`（RVA 0x50BE03C）处理 `MBGLLGNGMAH`，
保留未更新的属性并同步场景角色。全量通知用于卸下装备后去除旧加成，
增量通知用于指定属性的更新。GUID 保留完整 64 位，属性表中的 float 和零值均保留。

## 验证

`EquipmentStatsProtocolTest` 使用原始客户端描述符和本地资源表快照，
通过真实更换请求、库存方法及 `Avatar.recalcStats` 计算属性，
再解析发送到客户端的原始 4.8 属性通知并与计算值逐项比较。
测试覆盖武器等级与突破、武器常驻加成、圣遗物主副词条、两件套加成、
角色间互换、卸下后移除加成、反复重算不叠加，以及增量更新中的零值。
测试替换数据库保存，不修改玩家存档或启动服务端。

协议和资源证据：`analysis/jar-build/equipment-stats-4.8-evidence.json`。
原始描述符：`src/test/resources/protocol48/equipment-stats-4.8.pb`。
资源快照：`src/test/resources/protocol48/equipment-stats-resources-4.8.json`。

Java 17 编译、JAR 打包及压缩条目 CRC 检查通过，15 项装备属性测试和之前的
144 项回归测试全部通过，共 159 项，无失败、错误或跳过。
与 v15 JAR 相比仅 `proto48/runtime.json` 变化；全部服务端类和已有协议规则保持一致。
资源文件和配置文件未修改，启动脚本已切换至 `grasscutter-login48-v16.jar`。

构建校验：`analysis/jar-build/login48-v16-validation.json`。
2026-11-20 客户端实际复测通过，用户反馈：“修复好了”。

## 使用

在旧服务端窗口输入 `stop`，正常关闭后运行 `run-login48.cmd`。
完全退出并重启客户端；查看同一角色更换不同基础攻击力的武器、
装备及卸下带攻击力词条的圣遗物时，角色面板是否立即变化，
并退出重登确认属性正确。

武器详情会将数值取整，角色攻击力还受已有武器、百分比加成及固定攻击力影响，
因此换武器后的面板差值不一定等于新武器详情中的数字。
