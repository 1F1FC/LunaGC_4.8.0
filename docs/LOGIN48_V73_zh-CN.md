# v73：按用户要求恢复 v70 的放置位置

针对 v72 道具显示到角色脚下的反馈，恢复 v70 的客户端落点处理及默认出生类型，保留晶蝶诱捕装置的状态同步和界面交互修复。等待客户端验证后再上传仓库。

## 修改

- 直接检查保留的 `grasscutter-login48-v70.jar` 字节码：`HandlerWidgetDoBagReq` 使用客户端 `widget_creator_info.location_info` 的位置和旋转，不额外加角色前方偏移；生成实体没有设置特殊 born type（默认 0）。
- `WidgetGadgets48` 直接使用客户端传入的放置坐标，支持 creator 信息和顶层 location 两种请求形式。保留坐标合法性、距离、拥有物品等检查。
- 删除 v71/v72 增加的前方位移与脚下兜底。请求没有有效放置点时返回失败，不消耗材料、不创建脚下实体，也不替换已存在的道具。
- `EntityWidget` 恢复默认 born type 0，不强制使用 Ground 或 InAir，避免覆盖客户端计算的放置表现；气球也完全采用客户端给出的空中位置。
- 晶蝶装置的 `WispCageData`、通知、登录快照和 UI_INTERACT 修复保留。没有回退跟宠或其他功能，没有改变口袋锚点的独立持久化流程。

## 验证

新增 `WidgetPositionV73Test`：直接把同一原生 4.8 放置请求分别交给保留的 v70 JAR 和当前实现，核对尘歌壶及烟花筒的位置、旋转和出生类型。v70 的两项基准测试通过。另覆盖顶层坐标的高度保持，以及缺少快捷放置点时不破坏已有晶蝶装置。

旧测试使用真实放置坐标构造请求，更新 v72 的“脚下兜底”和强制 Ground 预期，继续检查放置器、快捷入口、收回、消耗和晶蝶装置界面。

完整构建日志：`analysis/jar-build/login48-v73-final-build.log`。JAR 完整性、差异检查、SHA256 和回归数量见 `analysis/jar-build/login48-v73-validation.json`。沿用两项既有排除：启动真实服务的 `GrasscutterTest`，以及自定义祈愿表与默认夹具不匹配的 `FeatureProtocolTest.defaultBannerTableLoadsAndAnswersTheWishEntry`。

完整回归 **1316 项通过，0 失败、0 错误、0 跳过**，上述两项既有排除不计入数量。成品差异限定为两个放置逻辑类及版本常量相关类；协议、默认资源、依赖、晶蝶装置状态和界面交互代码逐字节保持 v72 内容。

成品：`grasscutter-login48-v73.jar`，同时更新 `grasscutter.jar`。两个直接启动脚本的 `-v` 检查均输出 `2.0.8-local-v73`，退出码 0。

SHA256：`b1e6aaaefe3161b8631ea420176b8a993945e6a3e9d60428f7840da6a87f7be6`

保留源码默认数据、运行配置、存档和旧 JAR；没有自动停止或重启现有服务，也没有提交或推送 Git。

## 客户端复测

停止旧服务，启动 `run-login48.cmd`，确认 `2.0.8-local-v73` 后重新登录、收回并重新放置。检查尘歌壶、烟花筒和晶蝶装置的落点是否恢复 v70 表现，并检查晶蝶装置界面仍可打开。背包与快捷入口都采用客户端传入的实际放置点；已有实体需要重新放置后才能使用新位置处理。
