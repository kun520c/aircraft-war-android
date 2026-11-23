# Android 与 Java 后端交接指南

Android 组员接手联网功能时，先用两个测试账号走通请求，再按首条 STATE 重建页面。下文给出当前主线的地址配置、断线恢复和成绩同步步骤。 [源码入口 · MainActivity](../android-app/app/src/main/java/edu/hitsz/aircraftwar/android/MainActivity.java)

从私有仓库克隆 `main`：`git clone --branch main https://github.com/kun520c/aircraft-war-android.git`。已有干净的 `main` 可执行 `git pull --ff-only origin main`。账号和成绩使用 HTTP v1，握手路径为 `/ws/v2/battle`。Android 正式客户端尚待开发，双真机、WSS 和校园网络待联合验收。[固定主线与测试证据](server/最终main集成与后端交付报告.md) · [JDK、数据库与可达地址](开发环境与运行指南.md) · [v2 完整报文](server/R4-C_WebSocket_v2_STATE与Android接入.md)

<a id="b10-android"></a>
## 用两个响应判断单机同步状态

在专用开发库启动服务后，在同一个终端执行以下示例。需要 curl 和 jq。每次执行创建一个示例账号，两次补传使用完全相同的请求体。

```sh
api=http://127.0.0.1:8080/api/v1
pilot="b10_$(date +%s)"
login_json=$(jq -nc --arg u "$pilot" '{username:$u,password:"ExampleOnly_password_2026"}')
register_json=$(jq -nc --argjson login "$login_json" '$login + {nickname:"飞行员甲"}')
curl -fsS "$api/auth/register" -H 'Content-Type: application/json' -d "$register_json"
token=$(curl -fsS "$api/auth/login" -H 'Content-Type: application/json' -d "$login_json" | jq -er '.accessToken')
score='{"clientMatchId":"solo-local-42","difficulty":"MEDIUM","score":240,"finishedAtMs":1794224000000}'
for attempt in 1 2; do
  curl -si "$api/scores/solo" -H "Authorization: Bearer $token" -H 'Content-Type: application/json' -d "$score"
done
curl -fsS "$api/leaderboards?mode=SOLO&difficulty=MEDIUM&page=0&size=20" -H "Authorization: Bearer $token"
curl -fsS "$api/me/matches?page=0&size=20" -H "Authorization: Bearer $token"
curl -fsS "$api/leaderboards?mode=COOP&difficulty=HARD&page=0&size=20" -H "Authorization: Bearer $token"
```

1. Android 在本地一次保存 playerId、clientMatchId、难度、分数和完成毫秒，显示“仅本地”。断网、超时或 503 时保留记录。恢复连接后只用同一账号和同一内容重试。
2. 201/created=true 或 200/created=false 均表示该记录已提交。将返回的 recordId 写回本地，再显示“已同步”。401 时重新登录原账号。409 显示内容冲突并保留原始记录供核对。400/413/415 应修正请求。错误总有 code、message。[请求、响应与错误 JSON](通信协议与成绩接口.md#b10-scores)
3. WebSocket 握手携带同一 Bearer。Android 用首条 STATE 决定大厅、战场、结果或空闲。ENDED 直接显示双方结果。有排名资格时刷新原账号的个人历史，查到相同 matchId 后显示“已同步”，尚未查到则显示“待确认”。退出或认证失效等 ABORTED 结束只显示对局结果。客户端只上报 SOLO。COOP 成绩由一个后台线程写入，最多 64 场等待，每场最多尝试三次。两名玩家的成绩同一事务提交。JVM 崩溃、队满或重试耗尽时，尚未提交的成绩可能丢失。[双端握手、RUNNING 和 ENDED 样例](server/R4-C_WebSocket_v2_STATE与Android接入.md)

## 结构、职责与 Android 顺序

`android-app/` 负责界面、触摸、生命周期、音频与本地数据；`game-server/` 负责认证、房间和服务端权威战斗；`game-core/` 为平台无关 Java 11 规则，双方共同维护；`legacy-desktop/` 只读参考。依赖关系及课程验收详见 [团队分工与实验验收.md](团队分工与实验验收.md)。

1. **A01** 构建现有骨架：实际安装 SDK、同步 Gradle，构建并启动 Debug APK；记录设备和版本。
2. **A02** 整理资源：读取图片、背景和声音，验证释放与重建。
3. **A03** Canvas：以逻辑场等比缩放并留边；两种屏幕比例核对触摸反变换。
4. **A04** 触控、冲刺、暂停：验证响应、回中、切后台与恢复；单机既有控制和联机方向输入分别处理。
5. **A05** 单机闭环：从菜单到移动、自动射击、碰撞、死亡与结果，接入共享核心。
6. **A06** 完整单机：按旧规则验收三难度、Boss、道具、升级、冲刺和音效。
7. **A07** 本地成绩：Room 保存、排序、删除、重启与离线状态；与联网成绩分离。
8. **A08** 账号及 WebSocket：配置地址，完成注册/登录/安全存储、过期重新登录、握手、心跳和错误处理；使用 `main` 的协议联调。
9. **A09** 房间。验证两人创建、加入、准备、离开、认证拒绝与 WAITING 恢复。Android 实现后由两位成员共同验收。
10. **A10** 联机渲染：用一条 RUNNING 重建两架飞机、敌机、子弹与 Boss，ENDED 展示双方得分。
11. **A11** 插值与恢复。对接 WebSocket v2，验证掉线提示、全量状态重建和旧缓存清除。按首帧 phase 恢复 WAITING 名单或 RUNNING 战场。
12. **A12** 在线成绩。用本地单机记录验证同账号离线重试、重登和冲突提示，在战绩页显示来源与联机贡献。

各项都是目标和验收条件，当前不是 Android 已完成记录。A07、A08 和网络页面可按依赖并行准备。

## 账号与凭据

客户端注册后再登录。保存登录响应的 `playerId`、`accessToken` 和 `expiresAt`，敏感凭据使用受 Android Keystore 保护的私有存储。注册、六字段登录响应、查询当前用户、Bearer 退出和 401 响应均有完整示例。[HTTP 联调样例](通信协议与成绩接口.md#http-联调样例)

遇到 HTTP 401 或固定期限已到，停止旧连接的输入，提示密码登录。新登录保留玩家身份并终止该账号原先的 RUNNING。临时断网且 Token 有效时，直接用原 Token 重建 WS，等待服务端首帧。Logout 用当前 Bearer 发空体 POST，204 后清除本地凭据。若离线退出，提示服务器尚未确认撤销。应用重启后是否仍可使用本地 Token，由服务端校验。


## 联机画面与生命周期

每次物理握手先递增连接代次，仅当前代次可更新 UI。新端主动等待首条 STATE。WAITING 替换名单。RUNNING 按逻辑宽高等比渲染，以 entityId 标识实体，整体替换双方玩家、敌机、子弹与 Boss。普通 tick 必须前进，重新握手可以收到相同 tick，也可以直接取得 ENDED。松杆发送 MOVE(0,0)，按住时发送当前轴值。基于登录会话和 matchId 对结算去重；收到下一房间的 WAITING 后，旧局消息不可夺回页面。[独立 Java 画面模型](../game-server/src/test/java/edu/hitsz/aircraftwar/server/battle/BattleStateClient.java)

## 真机联调

两台设备使用可达的主机地址和各自的测试账号，依次验证开局、共享 Boss、双方得分、断网、前后台切换、重连首帧、退出和再次开局。记录设备型号、OS、提交 SHA、网络和实际结果。无线网络、WSS 部署及 Android 双真机仍待验收。联机结束后，用两个账号分别从个人历史核对同一个 matchId。[本地地址与两台电脑](开发环境与运行指南.md#本地地址与两台电脑)
