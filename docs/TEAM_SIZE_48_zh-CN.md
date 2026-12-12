# 单人十六人队伍（v26）

产物：`grasscutter-login48-v26.jar`。关闭旧服务端后，通过 `run-login48.cmd` 启动，重新登录游戏。

v25 将 `server.game.gameOptions.avatarLimits.singlePlayerTeam` 从 4 改为 8，v26 进一步改为 16，
源码 `ConfigContainer.GameOptions.AvatarLimits` 的默认值也改为 16。
现有配置会覆盖源码默认值，因此两处一起修改。
联机人数分配继续使用 `multiplayerTeam = 4`。

服务端的编队校验、队伍复制、角色实体更新及进场通知均使用配置值或遍历完整列表，
支持保存和同步超过 4 名角色，无需扩大队伍预设数量或修改协议字段。
元素共鸣中的 4 是触发条件，与队伍容量无关。

## 添加角色

本次修改服务端容量，客户端编队界面的布局由客户端控制。
如果界面只能选 4 名角色，可先配好前 4 名，再用现有指令加入额外角色。
例如，当前有 4 名角色，且已拥有 21、23、25、31 号角色、它们不在当前队伍中时：

```text
/team add 21,23,25,31
```

这些短 ID 分别表示安柏、香菱、行秋、菲谢尔，完整 ID（例如 10000021）也可使用。
在服务端控制台操作在线玩家时，将 UID 替换为实际玩家 UID：

```text
team @UID add 21,23,25,31
```

可以继续添加已拥有且未在队伍中的角色，最多 16 名；已有 16 名时继续添加会被拒绝。
例如移除第 5 到第 8 名角色：

```text
/team remove 5-8
```

客户端显示、额外角色的点击切换、传送及重登后的行为需要进游戏复测。
若客户端编队界面保存的列表只有 4 人，会按该列表重新配置队伍；可再次用指令添加。

## 验证

v25 的 `WorldInteractionProtocolTest` 和 `SceneProtocolTest` 共 26 项现有回归测试通过，
覆盖编队回复、错误处理和进场协议；编队测试显式使用四人配置，因此不能替代八人客户端实测。
v26 新增 8/16 人编队、完整 GUID 回复及队伍复制、第 17 人拒绝的回归；
结果见 `analysis/jar-build/login48-v26-validation.json`。
v25 本地校验记录位于 `analysis/jar-build/login48-v25-validation.json`，
构建与打包日志分别为 `login48-v25-build.log`、`login48-v25-package.log`。
本机构建时通过 `-PbuildGitHash=1332433` 保留原版本标识。

## 回退

回退本次 v26 到 v25 时，先移除第 9 至第 16 名角色，停止服务端，
将配置上限改回 8，启动脚本中的 JAR 文件名改回 v25。
本次修改前的配置与启动脚本备份在 `analysis/jar-build/login48-v26-baseline/`。

以下为 v25 回退四人容量的历史说明：

保留 `grasscutter-login48-v24.jar`。本次改动前的配置、启动脚本和源码默认值备份在
`analysis/jar-build/login48-v25-baseline/`。
回退到四人容量前先移除队伍额外角色，然后停止服务端，将配置上限改回 4，
并将启动脚本的 JAR 文件名改回 v24。
