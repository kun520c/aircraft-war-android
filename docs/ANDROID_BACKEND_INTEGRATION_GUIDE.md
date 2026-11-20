# Android 与 Java 后端交接指南

当前联调使用 `review/r5-final-acceptance`，父基线是 R4 Draft #33。账号地址沿用 HTTP v1，战斗地址为 `/ws/v2/battle`。登录、两人建房与准备、首帧、MOVE、DASH、断线接回和自然胜利均有可解析的报文示例。Android 双真机、WSS 和校园弱网仍待验收，B10 排行榜未实现。[v2 接入示例](server/R4-C_WebSocket_v2_STATE与Android接入.md) · [R5 后端实测](server/R5_最终验收与Java简洁性审查.md)

## 结构、职责与 Android 顺序

`android-app/` 负责界面、触摸、生命周期、音频与本地数据；`game-server/` 负责认证、房间和服务端权威战斗；`game-core/` 为平台无关 Java 11 规则，双方共同维护；`legacy-desktop/` 只读参考。依赖关系及课程验收详见 [WORK_SPLIT.md](WORK_SPLIT.md)。

1. **A01** 构建现有骨架：实际安装 SDK、同步 Gradle，构建并启动 Debug APK；记录设备和版本。
2. **A02** 整理资源：读取图片、背景和声音，验证释放与重建。
3. **A03** Canvas：以逻辑场等比缩放并留边；两种屏幕比例核对触摸反变换。
4. **A04** 触控、冲刺、暂停：验证响应、回中、切后台与恢复；单机既有控制和联机方向输入分别处理。
5. **A05** 单机闭环：从菜单到移动、自动射击、碰撞、死亡与结果，接入共享核心。
6. **A06** 完整单机：按旧规则验收三难度、Boss、道具、升级、冲刺和音效。
7. **A07** 本地成绩：Room 保存、排序、删除、重启与离线状态；与联网成绩分离。
8. **A08** 账号及 WebSocket：配置地址，完成注册/登录/安全存储、过期重新登录、握手、心跳和错误处理；使用本轮分支联调。
9. **A09** 房间。验证两人创建、加入、准备、离开、认证拒绝与 WAITING 恢复。队友仓库外的实现进度及联合验收待确认。
10. **A10** 联机渲染：用一条 RUNNING 重建两架飞机、敌机、子弹与 Boss，ENDED 展示双方得分。
11. **A11** 插值与恢复。对接 WebSocket v2，验证掉线提示、全量状态重建和旧缓存清除。按首帧 phase 恢复 WAITING 名单或 RUNNING 战场。
12. **A12** 成绩与设备回归：B10 就绪后验收榜单、历史、补传及重试；结合单机、网络和生命周期进行双机测试。

各项都是目标和验收条件，当前不是 Android 已完成记录。A07、A08 和网络页面可按依赖并行准备。

## 账号与凭据

客户端注册后再登录。保存登录响应的 `playerId`、`accessToken` 和 `expiresAt`，敏感凭据使用受 Android Keystore 保护的私有存储。注册、六字段登录响应、查询当前用户、Bearer 退出和 401 响应均有完整示例。[HTTP 联调样例](PROTOCOL.md#http-联调样例)

遇到 HTTP 401 或固定期限已到，停止旧连接的输入，提示密码登录。新登录保留玩家身份并终止该账号原先的 RUNNING。临时断网且 Token 有效时，直接用原 Token 重建 WS，等待服务端首帧。Logout 用当前 Bearer 发空体 POST，204 后清除本地凭据。若离线退出，提示服务器尚未确认撤销。应用重启后是否仍可使用本地 Token，由服务端校验。


## 联机画面与生命周期

每次物理握手先递增连接代次，仅当前代次可更新 UI。新端主动等待首条 STATE。WAITING 替换名单。RUNNING 按逻辑宽高等比渲染，以 entityId 标识实体，整体替换双方玩家、敌机、子弹与 Boss。普通 tick 必须前进，重新握手可以收到相同 tick，也可以直接取得 ENDED。松杆发送 MOVE(0,0)，按住时发送当前轴值。基于登录会话和 matchId 对结算去重；收到下一房间的 WAITING 后，旧局消息不可夺回页面。[独立 Java 画面模型](../game-server/src/test/java/edu/hitsz/aircraftwar/server/battle/BattleStateClient.java)

## 真机联调

两台设备使用可达的主机地址和各自的测试账号，依次验证开局、共享 Boss、双方得分、断网、前后台切换、重连首帧、退出和再次开局。记录设备型号、OS、提交 SHA、网络和实际结果。无线网络、WSS 部署及 Android 双真机仍待验收。B10 榜单及战绩持久化仍待开发。[本地地址与两台电脑](DEVELOPMENT_GUIDE.md#本地地址与两台电脑)
