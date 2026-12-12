# 角色升级与突破（v26）

产物：`grasscutter-login48-v26.jar`，通过 `run-login48.cmd` 启动。
单人队伍上限同时从 8 调整为 16，源码默认值及当前配置均已更新。

## 原因与修复

升级时服务端已经计算经验、扣除材料、保存角色并发送属性通知，
但 `AvatarUpgradeRsp` 缺少 4.8 运行时映射，发送桥会丢弃成功回复。
客户端收到该回复才触发 `AvatarUpgradeNotify`（282）及升级界面的后续动作，
因此出现重新打开页面后才看到新等级的问题。

突破的 `AvatarPromoteReq`、`AvatarPromoteRsp` 均未映射。
处理器注册依赖已验证的 4.8 CMD，因此原有突破处理器没有注册，点击突破不能进入服务端突破流程。

本版补齐以下映射，沿用原有经验计算、材料/摩拉扣除、等级条件、属性重算及保存逻辑：

| 消息 | 4.8 原始类型 | CMD | 原始字段 |
| --- | --- | --- | --- |
| AvatarUpgradeRsp | FEOHGHDIFNE | 27277 | retcode=2、avatar_guid=4、old_level=7、cur_level=10 |
| AvatarPromoteReq | DJKEECDBGPP | 27214 | guid=8 |
| AvatarPromoteRsp | EECHDLBCEKE | 23751 | guid=7、retcode=10 |

升级请求继续使用 `BLFGFKPMGBJ`（26209），等级、经验和突破阶数通知继续使用
`MJEPPOEEKOL`（28304），战斗属性全量通知继续使用 `CCEDEEPOMIE`（28553）。

映射来源为原始 `raw.pb`、本地 4.8 ARM64 客户端代码与独立描述符快照。
升级回复在 `PCBGKACPOHP.OKBGDGOKHBK`（0x3b8cd58）触发 282 号界面事件，
升级页 `MNCAFEKEFIA.MNGEFAEILPE.NGJDJIEEHON`（0x6bfd948）使用回复中的前后等级。
突破页提交路径 `MNCAFEKEFIA.OCPJMLBPANC.BOBFCGAFGPC`（0x7a94dcc）
最终调用 `EOKDEBJCODH.JDGMLMONJFO`（0x76ea088）发送 `DJKEECDBGPP`。
`EOKDEBJCODH.AFPPCCFGDGJ`（0x76ea964）将 CMD 23751 分派给
`JGMOCECHHBP`（0x76ead8c）处理 `EECHDLBCEKE`。
结构相似的批量角色操作与好感奖励消息不用于本次映射。

## 验证及复测

`AvatarProgressionProtocolTest` 使用原始客户端描述符、六个角色的本地资源快照、
实际请求路由和库存/升级/突破方法；仅替换数据库保存与网络会话。
覆盖旅行者、凯亚、安柏、刻晴、芙宁娜、阿蕾奇诺的升级成功回复，
仅增加经验的回复，六个突破阶段的材料/摩拉扣除、突破状态通知、属性重算与保存，
突破后的继续升级、重复请求以及材料不足、摩拉不足和无效 GUID。
队伍回归覆盖 8/16 人配置、完整 GUID 回复与复制，以及第 17 人被拒绝时保留原队伍。

v25 上运行 47 项新测试，44 项失败：7 项升级回复丢失、36 项突破不生效、
1 项突破后继续升级失败。修复版的这 47 项全部通过。
连同原有协议、网络、数据库及新增队伍回归，共 302 项通过，无失败、错误或跳过。
当前自定义祈愿表使用 schedule 6666，沿用既有范围配置，排除默认 803/893 的一项默认祈愿表测试。
Java 17 编译、JAR CRC 和版本加载检查通过。

构建、复现和产物检查记录位于 `analysis/jar-build/login48-v26-*`。
自动测试不验证游戏画面，需重启服务端并重新登录客户端，实测以下操作：

1. 在角色界面使用经验书，观察等级/经验及完成状态是否立即更新。
2. 角色到达当前等级上限且材料足够时突破，再继续升级。
3. 退出重登，确认等级、突破阶数和材料数量保存正确。
4. 使用 `team add` 加入额外角色，复测 16 人队伍的显示、切换和重登。

v25 JAR 保留。配置、启动脚本、源码默认值和旧运行时映射备份位于
`analysis/jar-build/login48-v26-baseline/`。
