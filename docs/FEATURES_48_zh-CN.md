# 4.8 商城、祈愿、任务列表与对话修复（v18）

后续 v19 已更正本文 v18 中的两处请求识别：实际祈愿入口为
`FGKIJIDPNDE`（23369），商店查询为 `BDGABCGINLK`（7059，字段 8）。
本文下方保留 v18 的历史记录，当前修复和复测方法见 [祈愿入口修复](GACHA_48_zh-CN.md)。

四项故障存在共同的协议缺口：请求缺少命令号映射时，处理器不会注册；
通知缺少映射时，发送桥会丢弃该包；已知类型中未还原的字段也会被省略。
因此商城按钮和祈愿请求未进入业务处理，手动添加的任务虽已保存却未同步给客户端，
对话结束请求没有得到客户端能识别的回复，只能等待约 15 秒的客户端超时。

本版补齐以下命令及必要子消息字段，复用现有商城、抽卡、任务与对话逻辑。
没有缩短客户端超时，也没有修改抽卡结果或跳过费用校验。

| 消息 | 原始 4.8 类型 | CMD | 关键原始字段 |
| --- | --- | --- | --- |
| GetShopmallDataReq | ALEPEEFKHDL | 28582 | 空请求 |
| GetShopmallDataRsp | AGCHEJJADJL | 1302 | retcode=2，shop_type_list=13 |
| GetShopReq | NKPBONJCGHI | 7143 | shop_type=5 |
| GetGachaInfoReq | OMOAPNFADNK | 27972 | 空请求 |
| GetGachaInfoRsp | OMEEDCCPDOG | 23563 | list=2，retcode=5，gachaRandom=7 |
| DoGachaReq | ILFNBMNMDGG | 29671 | random=4，tag=10，schedule=11，次数=12，类型=15 |
| DoGachaRsp | KJBCFACFPBF | 26493 | schedule=1，次数=9，结果列表=12，retcode=14，类型=15 |
| GachaWishReq | PMCDLODCCNP | 21603 | schedule=10，类型=12，item_id=14 |
| GachaWishRsp | FOIIMGKIFOD | 7206 | schedule=6，item=11，最大进度=12，进度=13，类型=14，retcode=15 |
| QuestListNotify | EGBDJGCKJFE | 9266 | quest_list=11 |
| QuestListUpdateNotify | AEKCIJLFILB | 22545 | quest_list=4 |
| FinishedParentQuestNotify | HHPFFOKAJFO | 2779 | parent_quest_list=7 |
| FinishedParentQuestUpdateNotify | AEOLCGMNHHF | 8625 | parent_quest_list=13 |
| ServerCondMeetQuestListUpdateNotify | NNHFBCKGBAK | 20072 | del=3，add=9 |
| NpcTalkReq | HLNCMAGGBIG | 4726 | entity=7，talk_id=8，npc_entity=13 |
| NpcTalkRsp | HPMNJEDHAHL | 5675 | retcode=1，cur_talk_id=3，entity=4，npc_entity=7 |

`ShopGoods` 增加商品编号、三种货币价格、购买上限、最低等级及刷新时间；
`GachaInfo` 和 `DoGachaRsp` 增加卡池类型、资源路径、单抽/十连费用、
剩余抽取次数、定轨及展示列表等字段。`ParentQuest` 补齐状态与变量序号。
此前已有的协议字段保持一致。

## 静态证据

以下 RVA 均来自工作区内 4.8 ARM64 客户端，与 raw.pb 描述符中的字段编号和
dump.cs 的实际字段偏移对应，未用其他版本的相同编号推测。

- 商城入口：`DKNIMEJFHHM.JBOCNKMDHAK`（0x6ba0088）发送 ALEPEEFKHDL；
  `GGIHDMEDJDI`（0x6ba2990）发送 NKPBONJCGHI；
  `KNIANPKMAGI`（0x6b9d18c）读取 AGCHEJJADJL 中的店铺列表。
- 商品编号：`BLKCHLFENOO.FPAGNCLGEON`（0x3c734dc）以 NKAOOIPGAOJ
  偏移 0x78 的值作商品字典键，对应 tag 9。
  `NMGONBLLBCH.LKHNCMCNHGB`（0x6463d98）将 0x74、0x3c、0x48
  分别与物品 201、202、203 组成价格，即 hcoin、scoin、mcoin。
  `AHGDMFGMBBG`（0x645d964）将前置商品的上限 0x40 与已购数 0x50 比较，
  确定 tag 11 为 buy_limit。`AENBNEJHNAO`（0x645c7c0）将最低等级 0x6c
  与玩家等级比较。Shop 的 0x40 为刷新时间、0x4c 为城市声望等级，
  在 `BLKCHLFENOO.LKHNCMCNHGB`（0x3c739c0）复制到逻辑对象。
- 祈愿入口：`DKNIMEJFHHM.JHFJLEHDMKI`（0x6ba36a4）发送 OMOAPNFADNK。
  `NCGFOFCCLPC.COGFEBNPHFC`（0x83e92dc）发送 ILFNBMNMDGG；
  单/十抽调用方 `NCEDBDGFJDA.BDKEGNEJCHJ`（0x3aff984）分别传入 1、10。
  原始卡池到逻辑对象的复制在 `NKEGHNDFLCH`（0x644103c）；
  `JGODIBEIBBD`（0x3afedf4）用已还原的费用编号/数量构造 ItemParam，
  十连检查使用对应的 ten_cost_item_num，而非单抽数量。
  定轨请求由 `DKNIMEJFHHM.EFHICJOHOPJ`（0x6b9b990）构造。
- 任务：`HPHOEIIMFPE.NLLIDCOJOHM`（0x5e6d9d0）与 `MPEBICIDFJF`
  （0x5e6dad0）调用同一任务列表处理函数，分别传 true、false 表示初始与增量。
  父任务两处理路径（0x5e6e6c0、0x5e6e904）也有相同区别。
  条件集合更新处理器（0x5e65b38）先对 tag 3 调 HashSet.Remove（0xb514b60），
  再对 tag 9 调 HashSet.Add（0xb516270）。两条列表不能反置。
- 对话：请求构造 `HPHOEIIMFPE.EFMDHKNJOLM`（0x5e5b740）；
  回复处理 `PBILEIJAPKH`（0x5e64ae0）从 tag 3 读取当前 talk_id，
  随即调用 `InteractionManager.FinishCurrTalk`（0x6b61468）。

反汇编结果保存在 `analysis/jar-build/` 下的 feature、gacha、shop、mall、talk、
quest 相关分析文件。映射入口为 `protocol/4.8/runtime-overrides.json`，
执行 `python scripts/proto48/runtime.py` 生成打包资源。

## 验证与范围

`FeatureProtocolTest` 使用从原始 raw.pb 独立提取的描述符，
经真实处理器注册、收包转换、业务处理、出包转换验证商城与祈愿入口、
单抽和十连费用检查及错误码、定轨选择、抽取结果通知、
任务初始/增量/父任务通知，以及无需等待计时器的对话应答。
测试中的账号、库存、任务均为隔离对象，数据库保存被替换。
任务测试使用用户提供的 4016202 编号，验证手动添加后的未完成状态能同步。

已有 177 项回归与本轮 19 项测试共 196 项。打包结果、CRC、SHA256、
逐条协议差异及与 v17 JAR 的比较记录在
`analysis/jar-build/login48-v18-validation.json`。

当前配置中的 `questing.enabled=false` 控制自动任务推进，本次不修改该开关。
手动添加和登录通知不受它限制。本次修复任务显示与对话协议，
不代表所有剧情脚本、活动任务条件和自动任务流程已经适配完毕。
祈愿详情/历史的四个可选 URL 字段仍待还原，本版聚焦卡池显示和抽取流程。
未变更玩家存档、资源文件或服务端配置。

## 客户端复测（待用户确认）

在旧服务端输入 `stop` 正常关闭，再运行 `run-login48.cmd` 加载 v18，
等待加载完成后完全退出并重启游戏。

1. 点击商城，检查店铺页签和商品是否显示。
2. 打开祈愿，检查卡池与费用；有足够道具时分别测试单抽和十连。
3. 检查已有任务；若仍需添加，使用 `/quest add 4016202`，再看任务列表及重登结果。
4. 与普通 NPC 对话，检查选项及结束对话是否仍需等待约 15 秒。

只有客户端实际复测后才能确认四项游戏内故障是否全部消除。
