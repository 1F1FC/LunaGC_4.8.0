# 特殊分析变焦镜头修复（v32）

## 夏洛蒂长按战技的拍照模式（v32）

用户确认 v31 启用后留影机正常变化，但夏洛蒂长按战技仍执行普通战技。
原因是后台开关和夏洛蒂的战技分支使用两层状态：后台列表控制留影机，
队伍动态能力 `DynamicAbility_Toys_Charlotte_ZoomLens` 设置
`_Widget_ZoomLens_Active`，供夏洛蒂的 `Art_WidgetMode` 条件读取。
v31 缺少这项队伍能力，所以已有后台开关不能单独完成战技切换。

原始资源 `ConfigAbility_Scene_Toys.json` 定义了该动态能力的
`WidgetUseableMixin`：目标物品 220093，可用时把全局值设为 1，
不可用及能力移除时设为 0。`ConfigAbility_Avatar_Charlotte.json` 中
`Avatar_Charlotte_ElementalArt_WidgetMode_Check` 读取 Team 目标上的这个值，
把 `Art_WidgetMode` 设为 1 后进入含有 `ZoomLensPage` 的状态。

v32 在队伍能力列表末尾加入镜头动态能力；停用时移除，保留其余能力及编号。
启用／停用处理在发送后台状态后，向玩家推送队伍实体的 `AbilityChangeNotify`，
再发送成功回复。重登、场景切换生成的队伍能力列表也按保存的开关状态恢复。
因此已有启用状态可直接由新版的场景初始化加载，无需手动更换角色或队伍。

4.8 客户端的 CMD 81（`MBABEFKJIEM`）在处理函数 0x554582c 中，
通过 0x55458f8 比较队伍实体 ID，再在 0x5545930 更新队伍能力控制块。
继续使用既有协议映射：entity_id=1、ability_control_block=7。
本版没有变更运行时协议映射。证据在 `analysis/jar-build/zoom-lens-v32-evidence.json`
和 `v32-team-ability-change-native.asm`。

`ZoomLensAbilityProtocolTest` 使用原始能力资源与独立客户端描述符，验证资源条件、
启用后即时加载、停用清除、保持其他队伍能力、重复启用不重复添加、重登重建、
缺少物品以及队伍实体尚未创建的情况。旧 v31 的两项针对检查分别复现队伍能力缺失、
没有即时能力同步；新版完整结果写入 `analysis/jar-build/login48-v32-validation.json`。
修复版 443 项协议、网络和数据库回归通过，其中本次动态能力测试 10 项。
仍沿用既有测试范围配置，排除自定义祈愿排期与默认数据不匹配的一项检查，
未执行依赖实际开服的 `GrasscutterTest`。

产物为 `grasscutter-login48-v32.jar`，仍用 `run-login48.cmd` 启动。
关闭旧服、启动新版并重新登录后，启用镜头并长按夏洛蒂元素战技确认拍照界面；
再停用，确认恢复普通战技，之后测试换场景和重登。客户端实际效果仍需游戏内复测。

## 背包启用按钮（v31）

问题：背包中点击「特殊分析变焦镜头」（物品 220093）的启用按钮没有反应。

镜头使用后台小道具启用状态，与快捷栏装备状态分开。
旧版已有 `ChangeWidgetBackgroundActiveStateReq` 的请求转换规则，但没有对应
处理器；成功回复、后台状态通知和登录快照中的后台启用列表也没有完整映射。

本次新增该镜头的启用／停用处理，检查背包中是否持有镜头，变更后先保存玩家状态，
再推送后台启用列表和结果回复。启用不会消耗镜头，也不会替换快捷栏已有道具。
重复启用或停用仍返回结果，但不重复保存。已移除物品的激活状态允许停用清除。
其他道具通过这个处理器请求启用时会返回不支持的物品错误。

玩家新增持久化集合 `backgroundActiveWidgetList`，旧账号缺少该字段时为空。
登录时在 `AllWidgetDataNotify` 中同步保存的列表，退出重登后保留启用或停用状态。

| 消息 | 原始 4.8 类型 | CMD／字段 |
| --- | --- | --- |
| ChangeWidgetBackgroundActiveStateReq | NHCPKKOJBDE | CMD 4806，material_id=7，is_active=8 |
| ChangeWidgetBackgroundActiveStateRsp | LIKOCJKLALA | CMD 4328，retcode=7，material_id=14 |
| AllWidgetBackgroundActiveStateNotify | AMBMNNBEDJM | CMD 21926，background_active_widget_list=15 |
| AllWidgetDataNotify | JNMPOGLGNAD | CMD 24640，background_active_widget_list=9 |

沿客户端实际发送和消费代码确认上述消息：发送函数 `FHOCINKDELK.ALGLFKHJDLE`
位于 0x496ce14；结果处理 0x496cb6c 读取 retcode、material_id 的偏移为 0x20、0x1c。
状态通知处理 0x496c8cc 和登录处理 0x6139664 均调用 0x496c9c0 更新同一后台集合，
登录列表位于消息偏移 0x78。这里不使用管理快捷栏槽位的 `WidgetActiveChangeNotify`。
证据保存在 `analysis/jar-build/widget-v31-evidence.json` 和 `v31-widget-*.asm`。

`WidgetBackgroundProtocolTest` 使用独立原始描述符验证请求路由、成功及失败回复、
启用／停用、保存顺序、重登同步、重复请求、物品缺失、快捷栏保持和不消耗镜头。
旧 v30 针对回复及登录状态的两项检查均失败；修复版结果记录在
`analysis/jar-build/login48-v31-validation.json`。
修复版 433 项协议、网络和数据库回归全部通过，其中本次后台小道具测试 15 项。
沿用既有测试范围配置，排除使用默认祈愿表的一项检查（当前工作区为自定义排期 6666），
未执行依赖实际开服的 `GrasscutterTest`。

产物为 `grasscutter-login48-v31.jar`，仍由 `run-login48.cmd` 启动。
打包沿用 v30 的默认活动配置，使用既有 `v30-package-resources.gradle`；
工作区另外修改过的默认活动配置源码保持原样。保留 v30 JAR 和修改前的源码备份。

关闭旧服并启动新版、重新登录后，在背包依次启用和停用镜头，确认按钮状态和提示，
再启用、退出重登确认状态恢复；最后装备留影机或使用夏洛蒂长按战技验证变焦留影。
客户端实际按钮及拍照效果仍需游戏内复测。
