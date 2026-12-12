# v70：阿蕾奇诺普攻命中扣除生命之契

针对 v69 客户端反馈“普攻无法消耗生命之契，大招可以”，修复两处可以通过原生 4.8 战斗报文入口复现的漏扣路径，等待客户端复测后再上传仓库。

## 原因与修复

- v69 只识别 `ATK01_Plus` 等七种动画事件，漏掉了 4.8 `ReplaceEventPatternMixin.newPatterns` 中的 `Arlecchino_Attack01_Plus` 至 `Arlecchino_Attack06_Plus`。补齐这六个资源定义的事件；精确匹配，避免重击和未知名称被当成普攻。
- `Scene.handleAttack` 先结算伤害，再处理扣契；致死伤害会在 `GameEntity.damage` 中移除目标，旧逻辑再次从场景查找目标时得到空值，直接跳过扣契。改为将本次伤害入口已验证的目标传给扣契处理，继续核对实体编号与场景归属。后续发给已移除目标的旧命中仍然在场景入口被拒绝。
- 沿用当前生命之契的 7.5% 扣减、30ms 多目标去重及生命上限 30% 的附魔门槛；生命之契低于门槛后的残余仍由大招清除。
- 大招沿用 v69 的清契、回血和空放兜底流程；共享目标引用修复也让致死大招命中能正常进入已有的命中结算。

只读取 `K:\AstaPS` 的 `Scene.java`、`ArlecchinoBoLUtil.java` 和对应战斗测试，对照事件识别及命中结算方式。最终事件名称由本地 4.8 `resources/BinOutput/Ability/Temp/AvatarAbilities/ConfigAbility_Avatar_Arlecchino.json` 核对，没有引入其他版本的协议或哈希猜测。

## 验证

- 新增 `ArlecchinoNormalV70Test`：19 项测试通过真实 `GameServerPacketHandler`、`UnionCmdNotify`、`CombatInvocationsNotify` 到达 `Scene.handleAttack`，覆盖六个事件别名、真实伤害和死亡移除路径、30ms 内多目标、迟到的无效目标、重击/下落/战技/未知事件、低于门槛的残余及致死大招。
- 原始报文使用已归档的独立 4.8 descriptor `photo-swim-combat-4.8.pb` 构造，预期字段不由运行时映射表反向生成。
- 改动前，新增 19 项中有 10 项失败，其他 9 项通过；旧逻辑的编译类与保留的 v69 JAR 中对应类逐字节相同。改动后，新测试与 v69 清契测试共 46 项通过。
- 完整回归 **1251 项通过，0 失败、0 错误、0 跳过**，JAR 校验见 `analysis/jar-build/login48-v70-validation.json`。延续排除真实启动服务的 `GrasscutterTest`，以及自定义祈愿表与默认夹具不匹配的 `FeatureProtocolTest.defaultBannerTableLoadsAndAnswersTheWishEntry`；这两项排除不计入上述数量。
- 构建时发现本地源码中的 `ActivityConfig.json`、`Shop.json`、`Spawns.json` 与部署中的 v69 默认数据不同。通过 `analysis/jar-build/v70-scope.gradle` 在构建输出目录暂存 v69 的这三份数据，保留源码和运行数据；成品与 v69 的差异限定为两个逻辑类及版本常量相关类。协议映射、依赖和成品默认资源逐字节保持一致。
- JAR ZIP CRC、Java 17 字节码、编译类一致性、运行配置及旧 v69 JAR 的完整性均通过校验。完整构建日志：`analysis/jar-build/login48-v70-final-build.log`。

成品：`grasscutter-login48-v70.jar`，并同步更新 `grasscutter.jar`。`run-login48.cmd` 和 `start_config.cmd` 已指向 v70，两个直接启动脚本的 `-v` 检查均输出 `2.0.8-local-v70`，退出码 0。

SHA256：`c324769f4c046d0510a66f858773e992a5c510afb0395152f317a23067992cb6`

## 客户端复测

1. 在旧服务端控制台输入 `stop`，再启动 `run-login48.cmd`，确认版本为 `2.0.8-local-v70` 后重新登录。
2. 战技挂标记并重击吸收，取得高于生命上限 30% 的生命之契。
3. 用火附魔普攻连续命中不会立即死亡的敌人，观察生命之契逐次下降；再检查一击击杀敌人时也会扣除。
4. 检查一次普攻同时命中多个敌人时不会重复扣除；空挥、重击和下落攻击不套用普攻扣减。
5. 生命之契低于生命上限 30% 时会保留残余；再使用大招验证清契和回血仍正常。

没有自动停止或重启现有服务，没有提交或推送 Git。客户端实际操作与血条显示仍需用户验证。
