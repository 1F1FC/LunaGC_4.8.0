# 星轨王城的试炼：开始挑战入口（v47）

日期：2026-11-22。成品`grasscutter-login48-v47.jar`，102557935字节。
SHA256：`ac5c2eb8dce98985233f1300c7f70809e714ba7f1237bf0a385b95db7ad06802`。
`run-login48.cmd`已切换至v47，保留v46；没有重启正在运行的服务端。

## 定位与修正

开始按钮`EKKACGFCLNE.ENDNKHOAHIP`（0x503f624）调用`EOEMAGMPOOP.CFAMPLLCBCM`（0x5473348），发送独立的童话国战斗入场请求，不能用雀雀球/飞帽的ActivityStartClientPlayReq代替。此前没有注册该处理器。

- 原生请求ALOBOJGLIFF，CMD26922：关卡字段2、难度字段4、第一队角色ID字段7、第二队字段3。两队均支持原生packed/unpacked整数编码；角色ID按玩家实际持有角色转换为GUID。
- 原生回复FJABHIMPDHL，CMD22789，返回码字段10；非法/缺资源/传送失败等路径也返回回复，防止静默丢弃。
- 四关按实际配置进入副本9113–9116，对应场景47817–47820。校验活动开放、结束及原生关卡开放标志，不绕过启用任务系统时的剧情条件。
- 校验两队各1–4名实际持有角色、队内不重复；两队间允许复用角色。使用既有临时队伍机制激活第一队，保存第二队本局选择，不改常驻队伍配置。
- 保存本局难度；原配置dungeonLevel为39/69/89，用于本局怪物等级选择。退出副本沿用既有临时队伍清理路径，返回场景100的真实入口25。
- 检查实际传送结果，避免既有DungeonSystem在传送被拒绝时仍返回true导致假成功；重复相同入场请求不重置已开始的副本。未修改通用DungeonSystem。

## 验证

27项新增测试从独立4.8原生描述符编码请求，经实际GameServerPacketHandler、DungeonSystem和TeamManager执行。覆盖四关×三档难度、角色顺序、队伍记录、错误请求、关闭/未开放活动、剧情条件、资源缺失、传送失败及重复请求。761项选定回归全部通过，47个测试套件，零失败/错误/跳过。

成品CRC、Java17版本加载、13条必需处理器注册及JAR变更范围校验通过。芙宁娜、浪船、雀雀球及原活动导航的类文件与v46逐项一致；runtime映射、config.json、ActivityConfig和scene100点资源均保持原样。记录：`analysis/jar-build/login48-v47-validation.json`，构建日志：`analysis/jar-build/login48-v47-build.log`。

## 尚缺的玩法资源

当前四个副本目录有scene Lua，但缺少实际战斗block/group脚本。六个本地资源包及可用扁平Lua数据中也未找到对应组；4.8公开源的精确首关block路径返回404，详见`analysis/jar-build/v47-combat-script-source-scan.json`。没有编造怪物波次、分数或通关。

本版补齐开始请求与入场流程，不能据此宣称副本内刷怪、两阶段战斗和结算已完整实现。请关闭旧服，运行原启动脚本并重新登录，由用户自行复测开始按钮能否进入副本，以及入场后的界面/机关/怪物情况。服务端日志前缀为`[FairyCombat]`。未操作游戏窗口、未直接修改玩家数据库；冒险之证仍暂停处理。
