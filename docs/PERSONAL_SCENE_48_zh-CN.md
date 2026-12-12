# 建筑入口点击无反应（v39）

产物：`grasscutter-login48-v39.jar`。继续使用 `run-login48.cmd` 启动。

## 原因与修复

“进入西风骑士团”、教堂、酒馆等建筑入口使用 `PersonalSceneJumpReq`。
原有 Java 处理器存在，但缺少4.8请求映射，注册时因 opcode 为0而跳过。
所以客户端点击后不会进入场景切换流程。

v39 补齐请求映射，沿用 `World.transferPlayerToScene` 发送新的进场通知与令牌。
目的场景、坐标及朝向均从入口资源读取，同时支持室内出口返回室外。
只有传送成功才记录前一场景并回复成功；入口不存在、缺少落点、目的场景不存在、
或传送被拒绝时回复 `RET_ENTER_SCENE_FAIL`（505），避免沉默或错误地报告成功。

| 消息 | 原生类型 | CMD | 原生字段 |
| --- | --- | ---: | --- |
| PersonalSceneJumpReq | JAMKAEMCJMC | 22384 | point_id=6 |
| PersonalSceneJumpRsp | DAKEIBLHKGH | 8942 | dest_pos=6, dest_scene_id=10, retcode=14 |

依据本地4.8原生代码：`KDOCBHOOPDC.CGEIFGMCMBG`（0x442930c）
构造 `JAMKAEMCJMC`，在0x4429444写入偏移0x1c的入口编号。
同一管理器的 `FNPBHFIHEKG`（0x4413a68）接收 `DAKEIBLHKGH`，
检查偏移0x2c的返回码。原始描述符与CMD提取结果独立核对字段6和CMD22384。

西风骑士团的实际资源路径为：

- 场景3、入口27 → 场景1004，标题 `UI_SCENE_ENTRY_ENTER_KNIGHT`。
- 室内落点约为 `(0.2393522, 0.02668158, 12.84647)`，朝向180度。
- 场景1004、出口1 → 场景3，使用出口配置的室外坐标。

## 验证与使用

`PersonalSceneProtocolTest` 使用独立冻结的4.8原始描述符构造请求，
经实际消息路由与 `World` 传送代码验证场景、坐标、朝向、响应和进场令牌。
测试覆盖骑士团进入与退出、教堂、天使的馈赠、琉璃亭、北国银行，
以及无效入口、普通锚点误用、缺失落点、缺失场景和传送被拒绝。
38项定向测试（含13项新入口测试）与578项完整回归均通过。
v38对照的两项入口测试均复现无响应；修复版通过。
Java17版本命令加载与JAR CRC校验通过。最终校验记录见
`analysis/jar-build/login48-v39-validation.json`。

关闭旧服务端，运行原脚本启动v39，重新登录后再点“进入西风骑士团”。
服务端日志应出现 `[PersonalScene]`，随后是新一轮 READY、INIT、DONE。
本次未自动重启正在运行的服务端，测试未操作真实玩家数据库。
实际客户端加载与室内NPC／任务仍需游戏内复测。
