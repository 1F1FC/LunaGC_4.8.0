# Fairy 按钮场景常量 v46 独立只读取证

**最终结论：`0xe5b2c04` 初始化值确为 uint32 100，两个按钮读取的是 scene100。不是3，也不能以BSS磁盘初态判为0。**

## 直接写入证据

真实初始化函数是 `BPHGOPCFMAI..cctor()`，RVA **0x3c8192c**，不是最初猜测的 `FIBEAGIDNLP..cctor()`。它没有通过字符串解析得到此值，而是把相邻float/uint打包在一次64位、寄存器索引的存储中：

```text
3c8192c: adrp x8,  #0xe5b0000
3c81938: mov  w11, #0x2a5c
3c8193c: mov  x12, #0x41200000
3c81940: add  x8,  x8, #0x1a4
3c81948: movk x12, #0x64, lsl #32
3c81958: str  x12, [x8, x11]
```

- 存储地址：`0xe5b0000 + 0x1a4 + 0x2a5c = 0xe5b2c00`。
- x12为 **0x0000006441200000**，ARM64小端写成 `00 00 20 41 64 00 00 00`。
- 因而地址0xe5b2c00的低32位是float10.0，地址 **0xe5b2c04** 的高32位是 **0x00000064 = 100**。
- 完整cctor已检查，目标地址仅有这次初始化写入，没有将它改回0/3的后续写入。未把其他ILFix热更新路径等同于这条普通初始化路径。

原始汇编：`analysis/jar-build/v46-fairy-actual-scene-cctor.asm`。可重跑、自动计算高32位的证据：`python -W ignore analysis/jar-build/v46-fairy-scene-constant.py 0x3c8192c`，输出 `WRITE 0x3c81958 ... delta 4`、**`WORD_AT_TARGET 100`**；记录于 `analysis/jar-build/v46-fairy-scene-constant-proof.txt`。

元数据对照：`BPHGOPCFMAI` TypeDef11242，`DNNIEIAGJEK` 为uint，FieldIndex51355，packed0x0200358c。此static bank的实际基址为0xe5af678，358c偏移对应目标地址；最初以e5af000直接加offset的猜测少了0x678。相邻 `KLCEKGAOHHO` 为float、packed0x02003588，对应同一64位初始化的低32位10.0，布局也一致。

## 已确证

- 两个按钮涉及的全局地址为 `0xe5b2c04`，位于 ELF 最后一个 PT_LOAD 的零填充尾部：段 VA0xdf43740、file size0x529b80、memory size0xb3c950。`image_u64()`返回0仅表示磁盘/BSS初态，不代表运行scene=0。
- `MMKIGFHJFNE.ACNACKMELBH.IJENNDIKHLN` 在0x5968c60 ADRP、0x5968c68加0xc04，0x5968c7c读取w3，0x5968c80调用 `LELCMJMEJCJ.EAMKHKKGKBJ(uint,JMMCCJMMHNB,uint,bool,float)`。同一地址在0x5fcad6c与当前场景字段对象+0x164比较，支持其为场景常量，不从float函数返回类型误判为float常量。
- 直接地址引用扫描找到0x390f7b4、0x50275cc、0x5968c60、0x5fcad60、0x6b16f0c等5个ADRP+ADD读取点。证据 `analysis/jar-build/v46-fairy-scene-readers.asm`。
- `FIBEAGIDNLP` 元数据确实有静态readonly int `JCJJJGKKNBH`，低24位offset0x3c04、packed0x02003c04；但尚未证明其原生运行地址为0xe5b2c04。
- 其cctor0x7c24bb8使用x21=`0xe5b2fd8`（0x7c24bf0 ADRP e5b2000，0x7c24bf8 ADD fd8），后续已见存储均在该基址正偏移。不能把3c04直接加任意猜测bank基址e5af000来等同目标地址。

## 已解决的排查阻碍

最初全体12486个已索引cctor的简单扫描只识别立即数偏移存储，漏掉了真实的 `str x12,[x8,x11]` 寄存器索引64位存储。通过FIBE整段static bank布局先校准bank基址，再定位BPHGOPCFMAI并补齐寄存器索引跟踪，已还原目标高32位100。此前「尚未确定100/3/0」只描述排查中间状态，现已由上述直接写入证据解决。

场景值100与本机4.8客户端导出的帽子NPC30603配置sceneId100相互支持，但本结论本身直接来自原生写入，不依赖NPC坐标推断。scene100已确认，并不自动证明任意活动markID、ConfigScenePoint编号或坐标正确；这些仍应分别由实际客户端资源验证。

工具 `analysis/jar-build/v46-fairy-scene-constant.py` 仅静态读取原生二进制。未改Bird/Boat或Fairy生产代码、未编译、未改客户端。
