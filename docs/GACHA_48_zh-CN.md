# 4.8 祈愿入口修复（v19）

产物为 `grasscutter-login48-v19.jar`，通过 `run-login48.cmd` 启动；
`run-login48.bat` 是同一启动入口的兼容脚本。

## 故障与原因

点击祈愿后进入云层，但仍保留主界面 UI，按钮无响应。
实际客户端发送了空请求 `FGKIJIDPNDE`（CMD 23369），
v18 却将 `HandlerGetGachaInfoReq` 注册在 `OMOAPNFADNK`（CMD 27972）上。
请求没有进入抽卡系统，客户端便一直等待卡池列表。

祈愿入口同时请求派蒙商店（类型 1001）。实际请求是
`BDGABCGINLK`（CMD 7059），`shop_type` 位于字段 8；
v18 使用了 `NKPBONJCGHI`（CMD 7143）及字段 5。
本版更正两处请求映射，沿用已有的卡池回复、单抽、十连、费用检查与定轨逻辑。

## 定位依据

- 工作区抓包 `recv_23369_UNKNOWN_1795182681494.bin` 的请求正文为空，
  紧接着出现 `recv_7059_UNKNOWN_1795182681599.bin`，商店类型为 1001。
  旧版没有发出对应的卡池回复。
- 4.8 ARM64 `NCEDBDGFJDA.KGNFKHFHELC`（RVA `0x643d290`）是进入祈愿的路径。
  `0x643d424` 通过元数据引用 `0xe693570` 构造并发送 `FGKIJIDPNDE`。
  该类型命令号函数 `0x7c136f0` 返回 `0x5b49`（23369）。
- 同一路径 `0x643d470` 传入 `0x3e9`（1001），并调用
  `DKNIMEJFHHM.FBLGBIJCEGD`（`0x6ba02c0`）。其元数据引用 `0xe708778`
  构造 `BDGABCGINLK`，将商店类型写入实例偏移 `0x1c`，对应原始字段 8。
- v18 引用的 `DKNIMEJFHHM.JHFJLEHDMKI`（`0x6ba36a4`）来自
  `DJDNNBCNPOB.KGMEJNAEBAA`（`0x4ccadc0`）的其他 UI 路径，
  不能用于识别点击祈愿图标时的请求。

映射源为 `protocol/4.8/runtime-overrides.json`；执行
`python scripts/proto48/runtime.py` 生成 `src/main/resources/proto48/runtime.json`。
构建时可通过 `-PbuildGitHash=1332433` 显式传入当前提交标识；本机构建采用该方式，
避免构建工具的子进程无法读取 Git 信息时丢失版本后缀。
本地分析证据位于 `analysis/jar-build/gacha-entry*`、`gacha-pause48.asm`、
`gacha-state48.asm` 与 `gacha-real-entry*`。

## 验证与复测

`FeatureProtocolTest` 新增两项入口回归：通过真实处理器注册和分发，
输入 CMD 23369 的空正文，以及 CMD 7059、字段 8 为 1001 的请求，
验证能返回 4.8 卡池列表和派蒙商店商品。原始测试描述符独立提取自 `raw.pb`。
两项测试在修改前均因没有回复而失败。

另新增默认卡池加载测试，验证常驻池、新手池以及新手十连消耗 8 个相遇之缘的配置。
检查期间被替换为 JSON 的 `Banners.tsj` 已按用户选择恢复为原始表格；
替换文件完整备份在 `data/backups/Banners-before-v19-20261120.tsj`。
同期新增、内容相同的 `data/Banners.json` 会覆盖内置卡池，也已移入
`data/backups/Banners-custom-before-v19-20261120.json`，使服务端恢复使用默认卡池。

编译、回归与 JAR 校验结果记录在 `analysis/jar-build/login48-v19-validation.json`。
回归范围沿用此前版本的协议、网络与数据映射测试；仓库中会实际启动服务端的
`GrasscutterTest` 本轮未通过启动检查，单独保留首次尝试日志，不计入上述回归。
自动验证不包含游戏画面，客户端实际复测仍需进行：

1. 在旧服务端输入 `stop` 正常关闭。
2. 运行 `run-login48.cmd` 或 `run-login48.bat`，加载 v19。
3. 完全退出并重启游戏，再点击祈愿，检查云层后是否出现卡池与祈愿 UI。
4. 使用足够的相遇之缘或纠缠之缘，分别测试单抽、十连与退出祈愿。

祈愿详情和历史网页的四个可选 URL 字段仍未还原；本次处理的是祈愿入口卡住。
