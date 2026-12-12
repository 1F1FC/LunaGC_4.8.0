# 替换皮肤黄圈超时（v28）

用户复现：妮露在当前队伍中，替换为莎邦之息（皮肤 207001、物品 340017），
或换回默认皮肤（0），界面转黄圈并提示网络响应超时；重新登录后皮肤已切换成功。

## 根因

v27 误将 `JBPODFANMIJ`（CMD 3396、entity_info=3）当作皮肤场景通知。
它和正确消息 `GNJOACLHLGG`（CMD 20884、entity_info=6）都只包含一个
`SceneEntityInfo`，仅从结构无法分辨用途。

本次沿 4.8 客户端分发和消费路径确认：

- CMD 20884 在分发函数 0x50bbaec 的 0x50bcf1c 分支，经 0xe6f4198
  解码 `GNJOACLHLGG` 并调用 `PCBGKACPOHP.DLKJIKMDHID`（0x3b88ce4）。
  0x3b88f38 读取 `SceneAvatarInfo` 偏移 0x7c，即 `costume_id`（字段 19），
  0x3b88f44 调用 `ONINMEEIAOO.CGEGNALOCGO`，随后执行场景角色模型替换。
- CMD 3396 在 0x50bd7f0 分支，经 0xe6f41b0 解码 `JBPODFANMIJ`，
  调用 `NJHCHGMCJDF`（0x50c4208）。0x50c436c 读取偏移 0xa0，
  即 `trace_effect_id`（字段 23），再调用 `NMFJBHFCEHB`（0x7cde0e8）。
  它更新轨迹特效，不会完成皮肤模型替换。

角色皮肤保存已经成功，已有成功回复处理器也正常，因此日志没有相应异常，
但客户端一直等待正确的皮肤变更通知。这与用户“重登后才生效”的反馈一致。

## 修改与验证

v28 仅更正运行时映射：`AvatarChangeCostumeNotify` 使用 `GNJOACLHLGG`，
CMD 20884，旧 Java entity_info 字段 2 映射到原始字段 6。
服务端业务类、现有解锁逻辑和资源保持一致。

回归测试按原始客户端描述符检查正确 CMD 和字段，覆盖全部 19 套可发放皮肤
与默认皮肤的双向切换，以及 16 人队伍中妮露 207001/0 连续互换、完整角色 GUID、
回复、保存和队伍当前角色保持。旧 v27 产物必须在这些检查中失败。
实测 v27 上 74 项装扮回归有 20 项失败，全部为通知 CMD 3396 与正确值 20884 不符；
修复版 74 项全部通过，连同原有协议、网络、数据库回归共 376 项通过。
沿用工作区既有范围配置排除一项默认祈愿表测试，因为当前使用自定义 schedule 6666。
测试不能替代客户端模型实际加载，需用户重启后复测。

产物为 `grasscutter-login48-v28.jar`，由 `run-login48.cmd` 启动。
保留 v27 JAR，修改前映射和启动脚本在 `analysis/jar-build/login48-v28-baseline/`。
证据为 `analysis/jar-build/costume-change-v28-evidence.json` 和 `v28-*.asm`。

关闭旧服后通过原脚本启动，重新登录游戏，在妮露装扮界面将莎邦之息与默认皮肤互换，
确认模型立即切换、黄圈结束，再退出重登确认保存。
