# Fairy 六组真实坐标 v46 定向核查

目标：漂流610002018/610002005/610002004；赠礼箱610003030/610001089/610001090。只读查证实际server Lua group或同等一手坐标，不以NPC替代、不猜坐标、不改生产文件。

## 本轮已查

- 工作区根 `J:/GI` 递归按六个组号匹配文件名，无匹配文件。此结果只表示本地未找到同名组文件，不表示客户端/服务端资源不存在。
- 已读取并沿用 `external-v45/waverider-resource-search-report.json` 的负面证据，未重复下载六个ZIP、Hiro420 4.8仅scene+dummy、Dimbreath exact4.8仅layout等已排查来源。
- grep.app API 精确查询 `scene100_group610002018` 返回HTTP429限流，未取得结果，不能记为零匹配。
- GitHub原站仓库搜索 `GCResources fork:true` 已保存 `external-v45/v46-group-new-gcresources-search.json`。首批结果主要为旧资源/CustomGCResources工具与fork，目前没有对应组文件或坐标证据。

## 后续本轮查询结果

- 工作区内另外按 `scene100_block*.lua`、`scene100.lua`、`*6100020*.lua`、`*6100030*.lua`、`*6100010*.lua` 查找，无匹配。没有找到可从block级groups列表还原的本地组坐标。
- GitHub仓库搜索 `GS_Lua fork:true` 返回Hiro420/GS_Lua和其他无关项目，没有新的Genshin server Lua来源。已保存 `external-v45/v46-group-gslua-forks-search.json`。
- GitHub搜索 `4.8 Lua Genshin in:readme` 遭HTTP403 `rate limit exceeded`，未取得结果，不记为零匹配，也未无限重试。
- 新候选仓库原站定向读取：`YuukiPS/GCResources@master/README.md`、`sergkovb/GCResources@main/README.md` 均HTTP404；`Merprose2/LunaGCR-Resources@7.0/.gitmodules` HTTP404，未提供另一个server Lua子模块来源。404只针对指定路径，未据此声称整个仓库不存在。

## 当前结论

六个GroupLink组均尚无可写入生产配置的已验证group坐标。本轮未找到真实 `scene100_group610002018.lua` 等同名server组文件，网络代码索引与GitHub仓库检索又分别限流；这属于未取得来源，不能说这些组不存在。没有生成伪造坐标、没有把NPC30603/30604等位置换成GroupLink坐标。

主浪船代理正在还原本机scene100_point25-30，属于另一条已有一手数据的路径；本文件不重复其工作，不将point坐标与GroupLink配置中的group坐标混为同一物件。
