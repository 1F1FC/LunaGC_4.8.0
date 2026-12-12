# v77：登录重连与会话关闭修复

本地候选版本，等待客户端验证后再上传仓库。未停止或重启当前正在运行的 v76 服务。

## 已确认的问题

`log.txt` 中存在 `GetPlayerTokenReq (4210)` 处理异常：旧会话的 `tunnel` 已被关闭回调清空，重复登录再次调用 `GameSession.close()` 时触发空指针，打断本次登录请求。

重复登录原先还会先调用一次 `Player.onLogout()`，随后在 KCP 关闭回调中再次调用，导致玩家重复保存、退出事件重复触发。远端关闭回调直接在网络线程修改世界状态，也会与游戏逻辑线程处理请求交错。

## 修改

- `GameSession.close()` 允许无通道、已断开和重复关闭，先完成一次玩家退出与保存，再关闭传输通道。
- `handleClose()` 只执行一次；即使玩家退出过程抛出异常，也会释放通道引用。断开日志允许地址为空。
- 重复登录通过上述统一关闭流程完成旧玩家保存，避免新登录加载后旧回调再次保存。
- KCP 断开时立即移除会话映射，再把退出处理交给游戏逻辑线程，避免继续分发已失效会话的数据。
- `run-login48.cmd` 和 `start_config.cmd` 指向 `grasscutter-login48-v77.jar`，`grasscutter.jar` 同步为相同产物；`run-java17.cmd` 与 `start.cmd` 均可加载 v77。

## 验证

新增 6 项会话关闭测试：无通道关闭、远端断开后再次关闭、重复回调只保存一次、保存先于传输关闭、无通道但有旧玩家的清理、退出异常时释放通道。旧代码在这 6 项测试中均失败，修复后均通过。

现有完整回归 **1381 项通过，0 失败、0 错误、0 跳过**。沿用两项既有排除，未计入上述数量：会启动真实服务的 `io.grasscutter.GrasscutterTest`，以及与本机自定义祈愿表不一致的 `FeatureProtocolTest.defaultBannerTableLoadsAndAnswersTheWishEntry`。

另检查 JAR 全部压缩条目 CRC、Java 17 字节码和编译产物一致性。与 v76 对比，变化仅包含会话相关类及版本常量，所有资源条目保持逐字节一致。`config.json`、旧 v76 JAR 保持原 SHA256。三种启动入口在独立检查目录中执行 `-version`，均输出 `2.0.8-local-v77`，退出码 0；这不等于客户端实测通过。

构建和验证记录：

- `analysis/jar-build/login48-v77-before-test.log`
- `analysis/jar-build/login48-v77-network-test.log`
- `analysis/jar-build/login48-v77-final-build.log`
- `analysis/jar-build/login48-v77-validation.json`
- `analysis/jar-build/login48-v77-version-{login,stable,start}.log`

JAR SHA256：`e152dd5b943b96dbdfdb2272afa2af353169dad3b567c1118f1fe954f2578929`

## 客户端复测

1. 在旧服务控制台输入 `stop`，等进程退出后运行根目录 `run-login48.cmd`。
2. 正常登录、进入场景，再返回登录界面并重新登录。
3. 重复断线、重连；如有两个客户端，可验证同账号再次登录时旧客户端退出、新客户端能进入游戏。
4. 调整一项可保存的状态后重新登录，确认进度保留；检查日志不再出现 `GameSession.close()` 的空通道异常。

回退时在根目录使用 Java 17 直接运行保留的 `grasscutter-login48-v76.jar`，或将 `run-login48.cmd`、`start_config.cmd` 中的文件名恢复为 v76。

本次针对日志确认的登录会话故障。历史日志中的缺失场景脚本、未实现 Lua 接口和相关机关异常仍需各自的游戏内复现，未在本版本中宣称修复。
