# v51：游玩超时、重登白屏的死锁修复

日期：2026-11-22。基线：v50。本次优先交付阻塞游玩的故障修复。

## 已确认的原因

对实际运行的 v49（进程 18808）和用户重启后的 v50（进程 12704）分别获取 Java 线程堆栈，两次均明确报告同一 Java 级死锁：

- Timer-0 在 Player.onTick 中持有 Player 锁，等待 FurinaTeamWaterWalk 锁。
- defaultEventLoop-2-1 处理技能网络包时持有 FurinaTeamWaterWalk 锁，调用 Player.getScene 又等待 Player 锁。
- 两个线程互相等待，定时更新与所有后续游戏登录包停止推进。HTTP 认证仍能成功，因此表现为先转黄圈、超时，随后重登白屏并继续超时。

证据：analysis/jar-build/v51-server-threads.txt 与 v51-server-threads-second.txt。这是服务端线程死锁，不是这两次故障中登录密码校验失败的现象。

## 修复范围

FurinaTeamWaterWalk 的 6 个公开状态入口统一使用现有 Player 监视器，移除反向嵌套的 helper 监视器；AbilityManager 中的惰性 helper 引用使用 volatile 安全发布。技能行为、持续时间、资源及协议均沿用 v50。本次不扩大为新的全队水上行走功能调整。

曾准备的通用网络分发层替代方案已撤回，GameServerPacketHandler 与 v50 完全一致。

新增两个并发测试：重现定时线程持有 Player、网络线程进入技能处理的交错顺序；验证技能入口不再依赖旧 helper 监视器。原有功能回归测试保留。测试日志改为仅写测试控制台，不再与运行中的服务端混写日志。

## 登录配置

config.json 中 account.autoCreate 已改为 true；account.EXPERIMENTAL_RealPassword 保持 false（修改前已经关闭）。新用户名首次从登录界面登录会自动建号；该模式不校验真实密码。其他配置字节不变，旧账号及玩家数据库未直接修改。

## 交付与重启

949 项自动化测试通过；Java 17 版本检查、26 个协议处理器注册检查及锁修复反射检查通过后，启动脚本切换到 grasscutter-login48-v51.jar。

已经死锁的旧 Java 进程不会因磁盘文件改变而恢复。请先关闭旧服务端，再运行 run-login48.cmd，客户端重新登录。若旧窗口的 stop 无响应，需要结束对应的旧 Java 进程；本次未代用户结束或重启进程。

## 前一批请求的检查结果

- 画外旅照·浮露之章：主任务 74514，关键解锁子任务 7451401；活动条件还要求前置子任务 39604。活动 ID 为 5201。依据是 MainQuestExcelConfigData、QuestExcelConfigData 和 NewActivityCondExcelConfigData 中 5201001 至 5201007 的条件。
- Boss 资源审计记录：analysis/jar-build/v51-boss-resource-audit.json。当前 enableScriptInBigWorld=true，场景脚本初始化后走脚本刷怪，而不是静态 Spawns.json。检查表中的 33 项 Boss 均能找到对应 Lua 文件；其中 10 项缺少同 ID 的静态刷怪兜底。“冰风组曲”的入口组未直接包含对应 Boss ID，需要继续核对其交互及关联组。仅凭这些静态结果，不能断言所有未出现的 Boss 都由配置导致；本次未批量补怪或切换世界刷怪模式。表中还混有 4.8 以后的 Boss，不能据此认为客户端 4.8 支持全部条目。
- unlockall 后每日委托仍显示未解锁：检查到缺少每日委托城市通知及相关服务端流程；尚未作为修复加入本次紧急包，需继续核实原生界面解锁判定，不能把只有开放状态通知等同于完整每日委托系统。
