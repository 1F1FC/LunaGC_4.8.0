# v78：全部 CMDID 自动审计与首批修复

本版对本机固定 4.8 客户端的 **3019 个 CMDID** 全部建立审计记录，检查实际 JAR 的处理器注册、请求状态、字段结构、字段读写和直接响应。原生协议来源与指纹见 `protocol/4.8/source-manifest.json`；Android 静态元数据复核了库、主元数据及启动元数据的 SHA256，没有运行或修改客户端。

全量遍历已经完成；全部游戏功能修复尚未完成。当前候选包处理下列有足够证据的问题，未上传仓库，也未重启当前服务。

## 审计结果

| 检查对象 | 结果 |
| --- | ---: |
| 原生 CMDID / 唯一 CMDID | 3019 / 3019 |
| 客户端发送消息，包含请求与通知 | 1048 |
| 服务端发送消息 | 1866 |
| 双向编解码消息 | 24 |
| 空编解码、用途仍待确认 | 81 |
| 当前源码中的实际处理器 | 270，不计空模板 `Handler.java` |
| 实际注册处理器 | 182 → **194** |
| 仍缺处理器的客户端发送消息 | **865** |
| 已有处理器但尚无可靠路由 | **76** |
| 语义名称尚未确认的 CMDID | 2106 |
| 没有命名路由的发送类，包含需另查的自定义编解码 | 126 |
| 已注册处理器中的直接响应待核对项 | 15 |

以上计数分别统计不同维度，存在重叠，不能相加。865 项包括客户端通知，不全是有 Req/Rsp 的请求；双向消息、3 个独立场景握手入口另按实际路由记录。缺少处理器表示缺少业务实现或入口，不能用空响应视为完成。未知名称保留原始标识，没有按旧版本编号猜接。

完整清单见 [CMDID_AUDIT_V78.csv](CMDID_AUDIT_V78.csv)，含全部原生 CMDID、原生名称、已知别名、收发方向、处理器、状态及发送证据。[JSON 报告](CMDID_AUDIT_V78.json) 另列 76 个未注册处理器、15 个直接响应检查项和 126 个发送类。报告中的 `structural_issues={}` 只表示已有桥接规则的结构检查通过，不能表示未实现的玩法已经可用。

## 本次修复

修正 **67 个消息、83 处字段**。主要包括武器和圣遗物强化前后等级、家具制作槽位与时间、尘歌壶角色召唤套装 ID、圣遗物转化数量、能力与奖励实体的若干状态字段。字段证据在 `protocol/4.8/cmdid-v78-field-evidence.json`，跨消息传播只采用已有原生字段身份及兼容类型；另有 5 项奖励字段因既有命名冲突而撤回，留在 `deferred_conflicting_fields`。

新增 **23 个消息规则**，其中 **12 个请求入口**：

| 请求 | 4.8 CMDID |
| --- | ---: |
| WeaponUpgradeReq，武器强化 | 25241 |
| CalcWeaponUpgradeReturnItemsReq，强化材料预览 | 963 |
| WeaponPromoteReq，武器突破 | 26311 |
| ChooseCurAvatarTeamReq，选择队伍 | 20634 |
| EnterTrialAvatarActivityDungeonReq，角色试用入口 | 26130 |
| GetActivityShopSheetInfoReq，活动商店页 | 7143 |
| HomeAvatarSummonFinishReq，角色召唤完成 | 5868 |
| HomeAvatarTalkReq，尘歌壶角色对话 | 24821 |
| PlayerChatReq，队伍频道聊天 | 7190 |
| PlayerSetPauseReq，暂停 | 21696 |
| QueryCodexMonsterBeKilledNumReq，图鉴统计 | 20066 |
| StartCoopPointReq，邀约入口 | 6874 |

请求定位结合原生字段锚点和发送函数，例如武器服务 `EOKDEBJCODH` 与库存服务 `PCFGBBKANPK` 的泛型发送元数据，将结构相同的强化和预览请求分开。新增入口表示请求能到达已有业务代码；其完整玩法和所有响应仍须逐项补齐。特别是暂停、队伍选择、队伍聊天、召唤完成等仍有响应或其他配套入口待恢复，不能宣称整个系统已修好。

本次同时补上角色试用回复、队伍聊天通知、实体移动通知、传送点解冻通知、角色删除、尘歌壶模块解锁、名片解锁、尘歌壶对话信息及通知/回复、机关 Lua 执行回复等规则。完整证据在 `protocol/4.8/cmdid-v78-request-evidence.json`。

其他修复：

- 请求状态检查使用解析后的请求身份，修正新角色选择 `SetPlayerBornDataReq` 仍拿旧常量比较而被拒绝的问题，并保留活动会话不能重复创角的限制。
- 家具制作按当前实际 Java 描述符读取字段，修正把索引发成角色 ID、开始时间丢失等问题。
- 活动商店开放时间改为 Unix 秒，避免毫秒强转为 int 后产生错误时间。
- 圣遗物转化先验证正数量、不同 GUID、五星圣遗物以及未锁定、未装备状态，验证失败不会进入扣物流程。
- 武器强化拒绝重复素材、把自身当素材、错误物品、负数材料及经验溢出；强化和突破失败返回原生错误响应，避免无响应等待。
- 防止武器精炼把目标武器自身当作消耗品。
- 将旧 v76 的供奉和套件规则补入生成器覆盖配置，规则重新生成后与当前规则完全一致。

## 自动验证

最终 **11152 项通过，0 失败、0 错误、0 跳过**：

- 9748 个字段用例，来自原始 4.8 描述符和实际编译 Java 描述符，覆盖现有桥接规则的非零值、负数、高位整数、定长数、集合、map 和消息字段，并以独立原生描述符解析。单独使用原生编解码的消息明确列为排除，沿用其专门功能测试。
- 8 项实际路由测试，核对原生请求到真实处理器的字段、强化预览回复、圣遗物转化数量、关闭商店的错误回复、角色选择状态和真实家具槽位。
- 15 项物品与活动商店业务测试，核对无效物品请求不扣物、失败回复、秒时间戳。
- 其余 1381 项既有回归，含 v77 登录会话修复。

继续沿用两个既有测试排除，不计入上述数量：`io.grasscutter.GrasscutterTest` 会启动真实服务；`FeatureProtocolTest.defaultBannerTableLoadsAndAnswersTheWishEntry` 与本机自定义祈愿表不一致。

15 个私有模型字段由现有服务器显式使用 `UnknownFieldSet` 构造，来源单列在 `protocol/4.8/cmdid-v78-private-model-fields.json`，并加入字段用例；未用缺少 Java 字段掩盖协议错误。

JAR 全部 ZIP CRC、Java 17 字节码及编译类一致性通过。相对 v77，JAR 只修改 6 个业务/路由类及版本常量、运行时协议规则；全部其他资源内容保持一致，`config.json` 和旧 v77 JAR 的 SHA256 不变。实际客户端点击和玩法结果尚未验证。

JAR：`grasscutter-login48-v78.jar`，兼容入口 `grasscutter.jar` 同步。

SHA256：`bcc232adbd46723883b04b6e9c8d85f0a9a200c1e63b010956f5163dd0e75f53`

## 启动与复测

在当前旧服务控制台输入 `stop`，退出后双击 `run-login48.cmd`，确认 `-version` 显示 `2.0.8-local-v78`。`start_config.cmd` 也已指向 v78；`run-java17.cmd` 使用相同内容的 `grasscutter.jar`。旧 v77 保留用于回退。

建议复测武器强化与材料预览、突破、圣遗物转化及强化显示、家具制作进度、尘歌壶角色对话、角色试用入口和之前没有即时响应的机关交互。未恢复的请求与回复以审计表为准。

## 复现审计

在独立工作目录运行，避免版本加载时写入在线服务的日志；该目录需要资源检查所用的 `resources/BinOutput`、`ExcelBinOutput`、`Server` 和 `ScriptSceneData` 文件夹。导出器不连接数据库、不启动 HTTP 或游戏监听：

```powershell
java -Xmx2g -cp J:/GI/Grasscutter_4_8_0/grasscutter-login48-v78.jar `
  J:/GI/Grasscutter_4_8_0/scripts/proto48/AuditRuntime.java `
  J:/GI/Grasscutter_4_8_0/analysis/jar-build/cmdid-v78
```

回到仓库根目录运行：

```powershell
python -X utf8 scripts/proto48/audit_cmdids.py `
  --runtime-export analysis/jar-build/cmdid-v78 --out docs/CMDID_AUDIT_V78.json
python -X utf8 scripts/proto48/build_bridge_corpus.py
```

现有本机 `analysis/proto48` 提供冻结原始描述符和 Python protobuf 依赖；其他机器需先运行原有 `scripts/proto48/run.py` 准备输入。普通 Java 构建使用已提交的测试夹具及 runtime 资源。

最终构建：`analysis/jar-build/cmdid-v78/final-build.log`；校验记录：`analysis/jar-build/cmdid-v78/validation.json`。完整审计没有对真实账号重放会扣物或修改存档的请求。
