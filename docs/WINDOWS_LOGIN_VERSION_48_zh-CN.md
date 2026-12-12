# Windows 进门后提示游戏已更新（v81）

2026-12-12 本机 Windows 客户端在 GetPlayerTokenReq 和 PlayerLoginReq 中均上报
`platform_type=13`，PlayerLoginReq 的 `client_data_version=25722854`。
只记录版本和平台的临时诊断已自动移除，没有保存账号、令牌或原始包。

此前 `Hotfix48Config.forLogin` 只处理平台 1、2、3、4、8，其他平台直接返回
不含版本信息的区服模板。实际 v80 JAR 对平台 13 的登录回包为
`client_data_version=0`、`client_silence_data_version=0`。
客户端登录响应处理会比较数据和静默更新版本，这与进门弹出重新登录提示相符。
本机资源、数据和静默更新 manifest 的 MD5 与已归档 4.8 配置一致。

v81 将所有平台共用的数据和静默更新版本及后缀与区服响应保持一致：

| 信息 | 版本 | 后缀 |
| --- | ---: | --- |
| 数据 | 25722854 | 8853cb1f62 |
| 静默更新 | 25353456 | 5cf8b1c426 |

资源 manifest 继续按已识别的平台选择。平台 13 在原始枚举中是
`CLOUD_THIRD_PARTY_MOBILE`，因此没有把它硬编码成 PC；遇到未识别的平台时保留
原区服的资源配置，不猜测资源平台，也不把客户端请求值直接当作服务端版本。
登录新增 `[LoginVersion]` 日志，只包含平台与响应中的版本号。

回归覆盖平台 13 的完整登录处理、默认/未知平台的共用版本、既有资源配置保留，
以及 PC、Android、iOS、PS4、PS5 的区服与登录版本一致性。
使用原始 4.8 描述符检查实际 JAR 回包；同项检查在旧 v80 上因版本为零而失败。
39 项登录、版本、密钥交换和 KCP 定向测试全部通过，失败、错误、跳过均为 0。
最终 v81 JAR 的独立描述符检查、全部压缩条目 CRC、主类入口和 Java 17 字节码检查通过。

本地产物为 `grasscutter-login48-v81.jar`，四个启动/构建脚本均指向 v81。
重启服务端后，Windows 重登时日志应显示 `platform=13 data=25722854 silence=25353456`。
未知资源平台且区服模板未设置资源配置时，日志中的 `resource=0` 表示未发送该配置，
不会再影响独立的数据版本。最终弹窗是否消失仍以 Windows 客户端复测为准。

源码推送至 `development`，不上传 JAR、不发布 Release。
