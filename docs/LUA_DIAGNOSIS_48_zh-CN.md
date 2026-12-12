# Lua 日志原因排查（v27）

检查范围：`logs/latest.log` 及近三份压缩历史日志。
当前日志中没有发现名为 Lua 校验/校验和失败的统一错误；实际存在以下几类不同问题。
本次按请求先定位原因，Lua 部分未修改代码或资源；v27 的修复范围为装扮同步。

## 最频繁的实际异常：实体控制器缺少场景上下文

`gadget 70510012` 的 `OnClientExecuteReq` 在当前日志中失败 45 次。
实际脚本是 `resources/Scripts/Gadget/ElementRock.lua`，第 9 行调用
`SetGadgetEnableInteract(context, this_group, this_config, false)`。

Java 堆栈明确为：

```text
EntityController.callControllerScriptFunc
 -> ScriptLib.SetGadgetEnableInteract
 -> ScriptLib.getSceneScriptManager
 -> Optional.of(null): NullPointerException
```

`EntityController` 只设置 `currentEntity`，没有设置 `sceneScriptManager`。
场景触发器则会在事件线程上设置这个线程局部变量；实体能力动作在另一工作线程上执行，
不能继承它，因此同一接口在不同调用路径下表现不同。
这是服务端脚本上下文问题，不能通过重新给皮肤、刷新客户端或屏蔽日志解决。
后续修复需要为实体脚本绑定正确场景，并在执行后清理/恢复上下文，验证并发和嵌套调用。

## 资源缺失

当前日志引用了 36 个实际不存在的场景脚本路径，其中蒙德场景 3 有 25 个、
希穆兰卡场景 100 有 10 个，另一个为其他场景。
例：`Scene/3/scene3_block3998.lua`、`Scene/100/scene100_block910009.lua`。
完整清单见 `analysis/jar-build/login48-v27-lua-diagnosis.json`。
`Scene/2147483647/...` 是隔离回归测试使用的虚拟场景，单独记录，不计入这 36 个路径。
缺少匹配脚本会影响对应场景机关、事件或任务逻辑，不能靠空 Lua 文件补齐实际行为。

`/lua/UID.luac` 缺失警告在当前日志出现 52 次。
它来自旧的 UID 水印客户端脚本加载，与场景脚本缺失及实体控制器空指针是不同问题。
没有证据表明这里是在检查 Lua 文件的校验和。

## 尚未适配的接口及 require 环境

`group 133002406` 的第 157 行调用 `CreateMonsterByConfigIdByPos`，
当前 `ScriptLib` 没有该方法，因此报 `attempt to call nil`。

`group 133001080` 引用 `Common/V3_4/Activity_SeaLampParkour.lua`。
公共脚本第 115 行读取 `defs.starter_gadget`，组脚本的 `defs` 却是局部变量。
当前 `fastRequire=true` 将被引用脚本单独执行，公共脚本无法取得该局部变量，
与日志 `action_gadget_create ... script:115 ... nil value` 相符。

其他组也存在 nil 值异常，不能仅凭同一异常文本认定根因相同。
`[LUA] Call unchecked GetServerTime`、`unimplemented`、`improperly implemented`
是服务端对接口实现状态的主动警告，不是校验失败。它们的具体影响取决于触发的脚本功能。

建议后续分别处理实体上下文、匹配的场景资源、缺失接口与 require 环境；
本次不宣称修复了所有 Lua 异常。
