# v72：放置落点与晶蝶诱捕装置界面

修复用户反馈的 v71 放置道具出现在角色前方空中，以及晶蝶诱捕装置无法打开界面。沿用 v71 跟宠与烟花等修复；等待用户验证后再上传仓库。

## 修改

- v71 在没有客户端放置坐标时，将角色位置沿朝向平移一米但保持 Y 值。该位置不是地面检测结果，在楼梯、坡面和地形边缘会悬空。地面放置器现在保留角色脚下的兜底坐标，不平移猜测落点；客户端提供的顶层坐标、creator 内坐标及旋转仍优先保留。
- 地面放置器从 `GadgetBornPlayer`（2）改为原生 `GadgetBornGround`（6）。风花节气球保持空中偏移，使用 `GadgetBornInAir`（1），不会被压到地面。没有按固定数值强减所有道具的 Y，也没有声称服务端具备完整地形碰撞数据；坡面、台阶及显示效果须由客户端复测。
- 4.8 的晶蝶装置需要单独的 `WispCageData`，实体列表不能代替装置状态。补齐 CREATED 状态、机关实体编号、场景编号、位置和旋转；放置、替换、收回、场景同步和登录总快照保持一致。收回后发送 NOT_EXIST，不保留可操作的旧实体编号。
- 补齐 `WispCageDataNotify`（23544），及登录 `AllWidgetDataNotify` 的原生字段 1051。旧 Java API 缺少该字段，使用私有模型字段 60002 经过协议桥接写入原生字段；私有字段不会发给客户端。
- 点击晶蝶装置时刷新状态并回复 UI_INTERACT，不再进入普通 `GadgetObject` 的采集路径；校验拥有者、同场景、交互开关、距离和 Gadget 编号。点击不会扣除装置或生成采集奖励。

本次修复界面初始化与交互入口，没有把投放矿石、自动计时收获等未实现玩法描述为已完成。

## 协议依据

读取归档的 4.8 descriptor 及 Android ARM64 dump，未修改客户端或运行资源。

- `ACFGGGEPGFA` 含 `WISP_CAGE_STATE_NOT_EXIST / CREATED / MATERIAL_DELIVERED / NOT_TAKE_REWARD`，由该枚举确定 `NIJFOHIKKPA` 为装置数据。
- 数据字段：位置 6、旋转 9、gadget_entity_id 11、scene_id 14、state 15；现阶段 finish time（4）为 0。
- 唯一通知父消息 `LEIFNKNOPIA` 字段 11，command getter `0x84560F8` 返回 23544；登录父消息 `JNMPOGLGNAD` 字段 1051。
- 客户端管理器 `JNBNNMLJPBC` 的 `PPNBCJELEBN(NIJFOHIKKPA)` 接收装置数据并发出 `WidgetWispCageUpdate`，对应 ARM64 入口 `0x3D561F0`；专用通知入口为 `CNNDGDAIHND(LEIFNKNOPIA)`。

## 验证

新增 `WidgetGroundV72Test`，用独立归档的原始 4.8 descriptor 验证真实请求路由、放置实体、原生出生类型、客户端落点高度、装置创建/移除状态、总快照和 UI_INTERACT 回包，并覆盖越距和其他玩家的请求。更新 v71 放置测试的出生类型预期。

对保留的 v71 JAR 运行 11 项落点及装置快照回归，11 项均失败，可复现旧版本缺陷。测试结果见 `analysis/jar-build/login48-v72-baseline-test.xml`。

构建日志：`analysis/jar-build/login48-v72-final-build.log`。完整测试数量、SHA256 及 JAR 差异检查见 `analysis/jar-build/login48-v72-validation.json`。延续两项既有排除：启动真实服务的 `GrasscutterTest`，以及自定义祈愿表与默认夹具不匹配的 `FeatureProtocolTest.defaultBannerTableLoadsAndAnswersTheWishEntry`。

完整回归 **1312 项通过，0 失败、0 错误、0 跳过**，其中新增 20 项；上述两项既有排除不计入数量。JAR ZIP CRC、Java 17 字节码、编译输出一致性及差异限定检查通过。

成品：`grasscutter-login48-v72.jar`，同时更新 `grasscutter.jar`。`run-login48.cmd` 和 `start_config.cmd` 已指向 v72，两个直接启动脚本的 `-v` 检查均输出 `2.0.8-local-v72`，退出码 0。

SHA256：`4eb68de5c82c16e73d087fa4f4464351b2274f53b68904198c6bc4a2b05687f5`

默认打包数据继续沿用 v71 的 ActivityConfig、Shop、Spawns，保留源码数据、运行配置、存档和旧 JAR。没有自动停止、重启现有服务，没有提交或推送 Git。

## 客户端复测

1. 在旧服务端输入 `stop`，启动 `run-login48.cmd`，确认 `2.0.8-local-v72`，重新登录后重新放置道具。
2. 在平地、坡面和台阶分别从背包和快捷键放置晶蝶装置、烟花筒、便携炉等，检查贴地及角色转向后的落点。气球应保持在空中。
3. 靠近自己的晶蝶装置，点击交互确认界面能打开；关闭后再打开，检查装置不会消失或扣除。
4. 收回再放置、传送后再放置，确认界面不引用旧实体。回归口袋锚点、跟宠与烟花。
