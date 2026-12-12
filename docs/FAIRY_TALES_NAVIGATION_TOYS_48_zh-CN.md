# 欢夏邪龙童话国：巧像需求与活动导航（v45）

## 巧像互换的“设置需求”

设置需求按钮是客户端本地操作：IKOAAGEJBNE.IKIHIDJBPFK（0x53d4484）调用虚方法
FOLNHCIONBE（slot 70），对应 OBDAHBNHLAB.FOLNHCIONBE（0x511cb24），直接打开需求对话框。

真正缺失的是初始化数据。KNMDIBENAAE.MCOJAFEPMGL（0x7475f68）读取活动的巧像区域列表；
v44 在 toy_detail 中只发送空对象，未发送 area_list；v45 补齐初始化所需的区域状态，
填入原配置的 3 个区域编号及开放标志，
开放日在第 1、4、6 天，不将任何巧像伪造为已获得。

已有愿望取自 ActivityInfo 的 map 字段 **123**（KGJGKCBGMLE，对象 +0x50）。
v45 通过内部载体将已保存的愿望桥接到这个原生字段；清空与换排期不会带入旧愿望。

| 操作 | 原生消息 | CMD | 字段 |
| --- | --- | ---: | --- |
| 保存需求 | JGNEFJDPHHD | 7900 | schedule_id=1, wish_map=5 |
| 保存回复 | NLBKFDHNNHG | 24981 | schedule_id=1, retcode=5 |
| 查询可赠库存 | PFFCOIOJJDO | 4853 | schedule_id=8 |
| 可赠库存回复 | JPEKOLCIEKB | 22892 | retcode=4, stock_map=11, schedule_id=13 |
| 查询好友需求 | EAGEEJMIJCO | 24443 | schedule_id=5 |
| 好友需求回复 | FFPHMEOHJLF | 9078 | entries=4, schedule_id=11, retcode=13 |
| 查询已收赠礼 | BBMPLKBAKEE | 1973 | schedule_id=14 |
| 已收赠礼回复 | EBNJGGANJEE | 9196 | entries=5, schedule_id=10, retcode=15 |

保存动作 KNMDIBENAAE.HFFPMOLAFNM（0x747855c）将选中巧像的数量设为 1，
调用 EOEMAGMPOOP.DGBDOOJEOBI（0x5465e64）发送保存请求。
KNMDIBENAAE.OnNotify（0x7475d14）等待保存回复触发的 0x5b4 通知来解除等待。
保存后同时推送最新 ActivityInfo，重新打开需求框时读取最新的原生 map。

新增处理器按玩家及活动排期保存需求；允许清空，验证有效巧像编号、数量与 5 种上限。
39 个编号来自本地 J:/GI/ExcelBinOutput/ActivityFairyTalesLotterAreaExcelConfigData.json。
可赠库存查询读取真实背包，不能把“希望获得的巧像”当作“已拥有巧像”返回。
好友列表使用真实在线好友及其已保存需求；本轮没有实现完整的赠送扣除、收件箱和领取事务。
不存在的赠礼不会被伪造出来。日志前缀为 [FairyTalesToy]。

FairyTalesToyProtocolTest 经实际路由、独立的原始描述符解码，覆盖原生区域列表前置条件、
活动详情中的愿望 map、保存、清空、错误编号、超过上限、关闭活动、错误排期、
排期隔离、空好友／收件箱和可赠库存不伪造巧像。
实际游戏界面的显示仍需使用新成品进行复测。

## “前往挑战”的客户端依赖（v46 更正）

v45 的“4801／4802 是 pointID”判断错误，用户实测四类导航按钮均仍无响应。
v46 已撤回这两个虚构 pointID 的解锁与显示补丁，并删除相应错误断言。
巧像需求设置已由用户确认有效，保留其实现。

- 战斗按钮 `FCFAINAKHND.NGIFDGPKFOG`（0x390f610）遍历 TransPoint 标记，比较的是 `GeneralMarkData.iconType`（+0x18）=4801，不是 markID（+0x1c）。
- 飞帽按钮 `EBFNFHKDEPN.AHHKDOCDOGJ`（0x50273f0）遍历 ScenePoint 标记，比较 iconType=4802。
- 原生点分类 `KDOCBHOOPDC.DJDODOOJCJG`（0x44082dc）在 TransPoint 配置的 `dungeonType`=46（ActivityFairyTalesCombat）时生成 icon4801。枚举对应 `JKPAHCNAHCI`，跳转表46→0x44088a8。
- 两个按钮的 scene 选择值均取自运行时全局0xe5b2c04；现已追到静态构造器的真实写入，值为100。该地址属于BSS，不能把磁盘初始零当成运行时值，证据见 `FAIRY_SCENE_CONSTANT_V46.md`。
- 急流飞驰：bundle20320101–20320103，组610002018、610002005、610002004。
- 巧像赠礼箱：bundle20320201–20320203，组610003030、610001089、610001090。

GroupLinkAllNotify 原生CMD23384、bundle_list=9，GroupLinkBundle center=10、scene_id=13、bundle_id=14。
客户端直接使用center作为目标位置；本轮不会填入零坐标或任意剧情点冒充原活动位置。
本机4.8客户端的真实scene100点25/27已还原并整合：25为战斗入口（dungeonType46），27为飞帽入口（npcType4802）。v46在关闭任务系统且活动2032开放、有效、达到第4天时，为这两个真实pointID补解锁/显示状态。`resources/BinOutput/Scene/Point/scene100_point.json`新增两条实际传送位置，18条原有点数据保持不变；原始资源、逐字节字段和解码器见 `NAV_CLIENT_V46_PROGRESS.md`。

急流/漂流类入口与巧像赠礼箱仍依赖上述六个GroupLink中心。当前未取得可信原始坐标，这两类按钮尚未修复；没有以NPC位置或零坐标替代。战斗/飞帽地图入口的实际界面效果也需用户用v46复测。

用户已选择自行游戏内复测；没有操作游戏窗口，也不会自动重启旧服。
