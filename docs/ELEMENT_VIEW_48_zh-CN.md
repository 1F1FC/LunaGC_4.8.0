# 元素视野实体高亮排查记录

状态：v24 修复已确认的元素能力数据解析和同步中断问题；元素视野实际高亮效果待用户复测。

交互约束：用户要求以后不操作电脑键鼠。后续只使用源码、日志、本地文件、
命令行编译和用户提供的截图；不得通过任何工具向游戏或其他窗口发送键鼠输入。

## 已确认现象

用户提供的截图中，元素视野下草地呈绿色，角色和附近矿石仍显示原有材质，
没有出现实体高亮。不能仅根据角色自身所属元素判断预期颜色；还需要区分
无附着状态的实体显示和潮湿等元素附着后的显示。

后续截图中角色已有水元素标记。用户明确确认截图时开启元素视野、使用 v23，
并确认切换 PC 界面也存在同样问题。启动参数不作为本问题的根因。
用户进一步确认，同一客户端连接其他服务端时元素视野正常，只有 v23 出现异常。
启动日志中的 `2.0.3-KeiLuna` 是 `Grasscutter.java` 中保留的固定显示文本，
不能用来推断用户切换了 JAR。

## 已核对内容

- 当前启动入口为 `run-login48.cmd`，目标为 `grasscutter-login48-v23.jar`。
- `SceneEntityInfo` 的实体类型、编号、角色/gadget 分支、运动数据和
  `EntityAuthorityInfo` 均在 4.8 转换规则中；实体的这部分字段号没有跨版本变动。
- 现有 `SceneProtocolTest` 包含实体出现通知与角色能力资源哈希的协议验证；
  本次重新运行 15 项测试，全部通过。日志为
  `analysis/jar-build/v24-element-scene-audit.log`，这些测试不验证实际渲染效果。
- `AvatarEnterElementViewNotify` 未接入，但不能把这个缺口直接作为显示故障的根因。

## 本地客户端静态证据

以下地址来自本工作区 4.8 Android ARM64 构建，只用于追踪逻辑，
不作为 Windows 客户端的补丁地址。

- `HDGCOBLGKKA.Tick`（`0x3edb65c`）分别更新后处理效果和实体高亮。
- `HDGCOBLGKKA.OLBFBLOFFHB`（`0x3edb39c`）读取实体管理器的
  `ALL_EX_GW` 列表，遍历角色和交互实体。
- `HDGCOBLGKKA.EGFCEGJCBKK`（`0x3edab74`）根据本地元素状态取得
  显示值，并交给渲染组件；没有等待元素视野通知回复的分支。
- `CGPFJEALLML.IDHJFEMOILL`（`0x684db98`）逐个更新实体 renderer 的浮点参数。
- 角色装备的对应参数由 `HDGCOBLGKKA.PCFAOCFMMMC`（`0x3edb294`）更新。
- 元素到材质参数的映射由客户端 `ConfigMetaConfig.effectCommonDataPathHashes`
  指向的本地效果配置加载。当前尚未取得运行时映射内容，不能据此认定配置缺失。

原始反汇编与查询结果保存在 `analysis/jar-build/v24-element-*.asm` 和对应文本文件中。
草地后处理正常不足以证明实体渲染更新已正常执行；现阶段也不足以认定故障必然位于客户端。

## v24 的同步修复

v23 只转换 `AbilityInvokeEntry` 的外层，`ability_data` 原样保留 4.8 字节，
但随后直接交给旧版 Java protobuf 解析。现有收包样本证实以下差异：

| 内容 | 4.8 | 原 Java 模型 |
| --- | --- | --- |
| 状态变化 action | 字段 8 | 字段 15 |
| 状态变化 modifier_local_id | 字段 4 | 字段 8 |
| 覆盖值列表 | 字段 13 | 字段 10 |
| 新能力记录 | 字段 8 | 字段 7 |
| killed | bool 字段 1 | bool 字段 6 |
| 能力浮点值 | key + float，零值可以省略 | 还需要 value_type 和 oneof presence |

`logs/latest.log` 的 01:33:50 记录了 CMD 1379 的异常：错误解析 killed 后尝试
恢复没有战斗属性的实体，触发空指针，导致该批次后续同步事件未处理。
收包中的 killed 数据 `0801` 在旧解析下变为 false；全局元素数值的 value_type
则落入旧模型的默认未知类型而被忽略。

新增 `AbilityMessages48` 在交给服务器能力模型之前转换上述已识别内容。
转发给其他客户端的仍是原始 4.8 字节；不会把旧版内部数据回发给客户端。
四个能力通知入口均隔离单条事件失败，避免后续有效元素状态一并丢失。
非战斗实体恢复状态时不再访问空的战斗属性表。

协议规则通过 `scripts/proto48/runtime.py` 从原始描述符及显式映射重新生成，
变动仅为 `AbilityMetaModifierChange` 的 action 和 `AbilityMetaReInitOverrideMap`。
`AbilityPayloadProtocolTest` 包含 9 项回归，使用原始 4.8 描述符及已保存收包字节，
验证元素数值、零值、状态索引和删除、死亡状态、新能力，以及四个通知入口的
失败隔离与转发字节保持。

252 项协议、网络及数据库回归通过（22 个测试类）。完整启动集成测试未通过，
且其全量加载影响同进程其他测试，因此与既有 v23 流程一样使用隔离回归范围。
当前工作区已有自定义 `Banners.json`（schedule 6666），默认卡池 803/893 的一项断言
不适用，通过本地测试初始化脚本排除；未为迎合测试修改该自定义资源。
打包保留当前工作区的自定义祈愿表和商店表。Java 17 的 `-version` 加载检查通过，
版本输出为 `2.0.8-1332433`；JAR 全条目 CRC 和修改类的 Java 17 字节码检查通过。
校验详情为 `analysis/jar-build/login48-v24-validation.json`。

客户端数据清单中 515 个数据文件的大小与 MD5 全部匹配，检查报告保存在
`analysis/jar-build/v24-client-data-integrity.json`。这只说明清单中的文件完整，
不证明客户端渲染逻辑无误。

## 复测

使用 `run-login48.cmd` 启动 `grasscutter-login48-v24.jar`，需要先正常关闭旧服务端，
并重新登录客户端。检查无元素附着的角色、潮湿角色和同一处矿石的元素视野显示。
当前尚未获得 v24 的客户端截图，不能声称实体高亮已经恢复。

潮湿截图已收到，不再重复要求同一测试。还需定位实体高亮刷新或颜色映射失效的
具体原因，并验证本次同步修复是否恢复角色和交互物的显示。

本次未改动游戏客户端、账号数据库或启动参数。保留 v23 用于回退。
