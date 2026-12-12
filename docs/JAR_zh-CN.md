当前本地候选产物为 `grasscutter-login48-v81.jar`，四个启动/构建脚本已同步。修复 Windows 上报平台 13 时登录回包丢失数据和静默更新版本的问题，根因、回归与复测方法见 [Windows 登录版本说明](WINDOWS_LOGIN_VERSION_48_zh-CN.md)。此前全部 3019 个 CMDID 审计、11152 项回归及未实现项见 [v78 说明](CMDID_V78_zh-CN.md)。

v56 本地修复版已编译，使用 `run-login48.cmd` 启动；生命之契、冒险之证、Boss、背包、`speed` 与 `give all` 的改动和复测范围见 [v56 说明](LOGIN48_V56_zh-CN.md)。

# 本地 JAR 构建与启动

v42 产物为 `grasscutter-login48-v42.jar`，`run-login48.cmd` 已指向该版本。
补回导能原盘入口 1344 的原始落点，支持单入口与入口列表选关请求，
纠正天赋升级的新旧等级映射，并兼容省略默认栏位的小道具装备请求。
36 项定向测试及 625 项完整回归通过，Java 17 加载和 JAR CRC 校验通过。
见 [导能原盘、天赋与小道具说明](RECHARGE_TALENT_WIDGET_48_zh-CN.md)。
保留 v41 JAR 和用户现有配置，实际游戏界面需重启重登后复测。

v39 产物为 `grasscutter-login48-v39.jar`，通过 `run-login48.cmd` 启动。
补齐建筑入口请求的4.8映射，修复“进入西风骑士团”等按钮无反应，
同步入口落点朝向，并在无效入口或传送失败时回复错误。
578项协议、网络和数据库回归通过，Java17加载及JAR CRC校验通过。
见 [建筑入口修复说明](PERSONAL_SCENE_48_zh-CN.md)。保留 v38 及此前修复。

v38 产物为 `grasscutter-login48-v38.jar`，通过 `run-login48.cmd` 启动。
补齐飞帽单个奖励按钮的请求和响应映射，复用实际发奖及防重复领取逻辑。
冒险之证按真实冒险等阶同步见闻、备战章节和目标，登录与在线升级均刷新。
565 项协议、网络和数据库回归通过，Java 17 加载及 JAR CRC 校验通过。
见 [单个领奖与冒险之证说明](HAT_CLAIM_HANDBOOK_48_zh-CN.md)。保留 v37 及此前修复。

v34 产物为 `grasscutter-login48-v34.jar`，通过 `run-login48.cmd` 启动。
补齐活动页面查看通知及按玩家、活动排期保存的已读状态，重登后恢复已查看状态，
修复每次登录都重复出现新活动红点。旧存档更新后需各活动打开一次。
472 项协议、网络和数据库回归通过，包含 18 项本次已读状态与 BSON 持久化测试。
见 [活动已读状态说明](ACTIVITY_READ_STATE_48_zh-CN.md)。保留 v33 及此前修复。

v33 产物为 `grasscutter-login48-v33.jar`，通过 `run-login48.cmd` 启动。
补齐童话国活动的 4.8 基础详情对象，修复开启活动后客户端在 UIInit 0.94
抛空指针、进场卡在最后一格岩元素的问题；活动查询与更新通知均补齐必需 oneof。
454 项协议、网络和数据库回归通过，包含 11 项本次活动详情兼容测试。
见 [活动导致进场卡住说明](ACTIVITY_SCENE_LOADING_48_zh-CN.md)。保留 v32 及此前修复。

v32 产物为 `grasscutter-login48-v32.jar`，通过 `run-login48.cmd` 启动。
镜头启用时为队伍加载 `DynamicAbility_Toys_Charlotte_ZoomLens`，补齐夏洛蒂
长按战技拍照模式所需的队伍全局标记；停用时移除能力，状态变化即时同步。
重登和场景切换按已保存的启用状态构建队伍能力，保留其他队伍能力和快捷栏装备。
443 项协议、网络和数据库回归通过，其中本次能力测试 10 项。
见 [变焦镜头说明](ZOOM_LENS_48_zh-CN.md)。保留 v31 及此前修复。

v31 产物为 `grasscutter-login48-v31.jar`，通过 `run-login48.cmd` 启动。
新增特殊分析变焦镜头（220093）的启用／停用处理，补齐回复和后台状态通知映射，
保存状态并在重新登录时恢复，不消耗物品或改动快捷栏装备。
433 项协议、网络和数据库回归通过，包含 15 项后台小道具测试。
见 [变焦镜头说明](ZOOM_LENS_48_zh-CN.md)。保留 v30 及此前修复。

v30 产物为 `grasscutter-login48-v30.jar`，通过 `run-login48.cmd` 启动。
补齐时间界面请求及目标时间回复的 4.8 映射，修复时间不变或跳到 00:00；
调整后立即同步，并修正设定时间时旧计时间隔被重复累加的问题。
新增 `time` 指令，可查询、设置 HH:mm、增加分钟数，控制台支持指定在线玩家。
418 项协议、网络和数据库回归通过，包含 29 项时间测试。
见 [时间调整说明](TIME_48_zh-CN.md)。保留 v29 及此前修复。

v29 产物为 `grasscutter-login48-v29.jar`，通过 `run-login48.cmd` 启动。
关闭任务系统时登录自动解锁活动入口，补齐活动详情与排期查询的 4.8 映射及处理，
同步活动类型、满足条件和目标进度，按排期时间标记开放状态。
389 项协议、网络和数据库回归通过，包含 13 项活动入口测试。
见 [活动入口说明](ACTIVITY_ENTRY_48_zh-CN.md)。保留 v28 及此前修复。

v28 产物为 `grasscutter-login48-v28.jar`，通过 `run-login48.cmd` 启动。
更正皮肤场景通知的原始消息、CMD 和 entity_info 字段，修复替换皮肤黄圈超时、
重登后才看到替换成功。见 [皮肤替换修复说明](COSTUME_CHANGE_48_zh-CN.md)。
保留 v27 及此前的解锁、升级、突破和 16 人队伍设置。

v27 产物为 `grasscutter-login48-v27.jar`，通过 `run-login48.cmd` 启动。
补齐皮肤/风之翼获取通知、重登时的已拥有列表及外观更换同步，新增解锁立即保存。
见 [装扮修复说明](COSMETICS_48_zh-CN.md) 和 [Lua 日志排查](LUA_DIAGNOSIS_48_zh-CN.md)。
保留 v26 及其 16 人队伍、升级和突破修复。

v26 产物为 `grasscutter-login48-v26.jar`，通过 `run-login48.cmd` 启动。
补齐角色升级成功回复和角色突破请求/回复的 4.8 映射，修复升级界面需要刷新及无法突破的问题；
单人队伍上限从 8 调整为 16。见 [角色升级与突破说明](AVATAR_PROGRESSION_48_zh-CN.md)。
保留 v25 用于回退。

v25 产物为 `grasscutter-login48-v25.jar`，通过 `run-login48.cmd` 启动。
单人队伍上限改为 8：同时修改源码默认值和当前 `config.json`；
额外角色可通过 `team add` 加入，使用方法与客户端复测见
[八人队伍说明](TEAM_SIZE_48_zh-CN.md)。保留 v24 用于回退。

v24 产物为 `grasscutter-login48-v24.jar`，通过 `run-login48.cmd` 启动。
修复已确认的 4.8 元素能力数据解析与单条事件异常导致后续同步中断的问题，
见 [元素视野排查与复测](ELEMENT_VIEW_48_zh-CN.md)。252 项协议、网络和数据库回归通过；
元素视野画面效果仍待用户重启服务端并重新登录后复测。保留 v23 用于回退。
当前工作区自定义祈愿表使用 schedule 6666，因此要求默认 803/893 的一项测试单独记录为不适用。

以下保留 v20 及之前的构建记录；原 v20 产物为 `grasscutter-login48-v20.jar`。
v20 补齐地图标记回复与 gadget 创建坐标，并为队伍配置失败补齐即时回复；见 [地图、荒星与队伍说明](WORLD_INTERACTION_48_zh-CN.md)。
v19 修正祈愿入口及其派蒙商店请求的命令号映射，处理进入云层后 UI 卡住；见 [祈愿入口说明](GACHA_48_zh-CN.md)。
v18 补齐商城、祈愿、任务列表和对话协议；v19 更正了其中两处请求识别，见 [功能协议说明](FEATURES_48_zh-CN.md)。
v17 补齐地图国家与区域同步；见 [地图国家说明](MAP_COUNTRY_48_zh-CN.md)。
v16 补齐角色属性通知，修复更换装备后面板数值不更新；见 [装备属性说明](EQUIPMENT_STATS_48_zh-CN.md)。
v15 修复资料编辑入口、头像、昵称、签名、生日和名片修改；见 [个人资料说明](PROFILE_48_zh-CN.md)。
v14 补齐武器、圣遗物更换请求及装备编号同步；见 [装备更换说明](EQUIPMENT_48_zh-CN.md)。
v13 为希穆兰卡等独立分层场景补齐数据同步，保留 v12 的分层协议适配；见 [分层地图说明](MAP_LAYER_48_zh-CN.md)。
保留 v11 的默认 GC 指令机器人（UID 99）、好友列表和私聊记录适配；见 [机器人说明](GC_BOT_48_zh-CN.md)。
保留 v10 的地图区域查询与点亮通知，修复锚点可用但底图全黑；见 [地图点亮修复说明](MAP_AREA_48_zh-CN.md)。
保留 v9 的 `unlockall` 功能状态通知、重复执行同步和保存；见 [解锁修复说明](UNLOCKALL_48_zh-CN.md)。
保留 v8 的地图锚点传送请求及解锁列表转换；见 [锚点修复说明](WAYPOINT_48_zh-CN.md)。
保留 v7 的普通控制台输入，支持在启动窗口输入指令后按回车执行；见 [指令说明](CONSOLE_zh-CN.md)。
登录与进场继续使用已实测通过的 v6 修复；见 [登录修复说明](LOGIN_48_zh-CN.md)。
下文记录最初的 `grasscutter.jar` 构建；最初构建遗漏了该运行时依赖。

产物：仓库根目录的 `grasscutter.jar`，包含运行所需的 Java 依赖，约 97.5 MiB。
基于 `development` 分支提交 `1332433dfa30e959bea58fb31cbf3cc4bd14bc55`，使用 Java 17、Gradle 7.4.2 构建。
本次只修复了自定义 JAR 文件名的 Gradle 属性读取问题，没有替换服务端协议类。

## 启动

在本机双击仓库根目录的 `run-java17.cmd`，或在 PowerShell 中运行：

```powershell
Set-Location 'J:\GI\Grasscutter_4_8_0'
.\run-java17.cmd
```

脚本使用本机已安装的 Java 17，最大堆内存为 4 GiB。迁移到其他电脑时，修改脚本中的 `GC_JAVA_EXE` 路径。

开服前需要：

- 与客户端、服务端匹配的游戏资源，至少包括 `resources/BinOutput` 和 `resources/ExcelBinOutput`；任务等功能还需要 `Server`、`ScriptSceneData` 等资源。
- 可连接的 MongoDB；默认连接地址为 `mongodb://localhost:27017`，可在首次生成的 `config.json` 中修改。

当前工作区缺少匹配的游戏资源，启动时会提示补齐资源后退出。编译成功不代表这个开发中的服务端已经兼容 4.8 客户端；先前解混淆的协议产物尚未接入服务端。

## 重新构建

在仓库根目录执行：

```powershell
$env:JAVA_HOME = 'C:\Program Files\Microsoft\jdk-17.0.19.10-hotspot'
& '.\analysis\jar-build\tools\gradle-7.4.2\bin\gradle.bat' `
  --gradle-user-home "$PWD\analysis\jar-build\gradle-home" `
  --no-daemon --console=plain --max-workers=2 `
  '-Dorg.gradle.jvmargs=-Xmx4g -Dfile.encoding=UTF-8' `
  -PskipHandbook=1 -PjarFilename=grasscutter jar
```

`analysis/jar-build/` 是本机构建缓存，不属于源码。如果没有该目录，可以在设置 `JAVA_HOME` 后使用 `gradlew.bat -PskipHandbook=1 -PjarFilename=grasscutter jar` 下载构建工具并打包。

不要先执行 `clean`：当前构建脚本会删除已提交的 `src/generated/` 协议源码，而仓库缺少重新生成它们所需的原始 proto。

## 本次验证

- Gradle 编译、打包成功。
- JAR 所有压缩条目的 CRC 检查通过，启动入口和必要依赖、语言、密钥资源均存在；主类字节码目标为 Java 17。
- 使用 Java 17 实际启动，能够生成配置并进入资源检查；缺少游戏资源时按预期退出。
- 在独立检查目录中仅创建资源检查所需的空目录后，`-version` 成功输出 `2.0.8-1332433`，退出码为 0；这只验证程序加载和版本命令，不代表游戏资源完整或已开服。
- 完整开服、数据库连接及客户端登录未验证。

构建、检查日志位于本机 `analysis/jar-build/`。
