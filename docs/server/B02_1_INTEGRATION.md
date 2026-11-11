# B02.1 后端接入说明

日期：2026-11-11。当前分支已实现后端访客会话签发与校验；依据 [C05a 待审契约](../PROTOCOL.md#c05a-访客会话契约提案)，不代表协议已获 Android 审核或跨端联调通过。C05a Draft PR #9 与 B02.1 Draft stacked PR 分别保留，后者暂以 `feature/server-session-contract` 为 base。

## 本地启动与配置

从当前完整仓库根目录执行，使用 JDK 21，无需 Android SDK、数据库或 Redis：

```sh
cd game-server
./gradlew bootRun
```

默认地址为 `http://127.0.0.1:8080`。另开终端检查健康状态：

```sh
curl --silent --show-error --fail http://127.0.0.1:8080/actuator/health
```

预期为 `{"status":"UP"}`。会话配置由 Spring Boot 绑定，默认来自 `SessionProperties`：

- `aircraft.sessions.ttl`：`PT2H`，固定有效期 2 小时，不因校验顺延；支持正时长覆盖。
- `aircraft.sessions.max-sessions`：`10000`，每进程最多存储 10,000 个会话条目，创建前回收过期条目。它是初始容量配置，不是负载测试结论或并发连接/对局能力。
- 对应环境变量为 `AIRCRAFT_SESSIONS_TTL`、`AIRCRAFT_SESSIONS_MAXSESSIONS`；零/负值或无法解析的配置使启动失败。环境变量名会移除属性名中的连字符，规则见 [Spring Boot 3.5 配置文档](https://docs.spring.io/spring-boot/3.5/reference/features/external-config.html#features.external-config.typesafe-configuration-properties.relaxed-binding.environment-variables)。

例如在单独的测试进程中使用容量 2 和有效期 30 秒：

```sh
AIRCRAFT_SESSIONS_TTL=PT30S AIRCRAFT_SESSIONS_MAXSESSIONS=2 ./gradlew bootRun
```

## 创建访客

`POST /api/v1/sessions` 无需已有 token。请求为 UTF-8 `application/json`，只允许一个字符串字段 `nickname`。JSON 结构与昵称的完整规则见协议；昵称拒绝控制字符和未配对代理项，去除协议列出的首尾空白后只允许 1–20 个 Unicode 码点的汉字、ASCII 英文字母/数字或下划线，内部空白、Emoji 和其他特殊符号均拒绝。汉字按 Unicode Han 中的 Lo 文字类别识别，包含扩展区汉字，不包含独立部首、迭代符号等 Han 符号；完整集合以协议为准。同名成功请求各自获得新身份。

可直接执行：

```sh
curl --silent --show-error -i http://127.0.0.1:8080/api/v1/sessions \
  -H 'Content-Type: application/json' \
  --data-binary '{"nickname":"  飞行员_A01  "}'
```

成功为 HTTP 201，`Content-Type: application/json`、`Cache-Control: no-store`。以下为与协议一致的占位样例，不是真实凭据；实际 ID、token 和到期时间每次变化：

```json
{
  "playerId": "guest-example-a",
  "accessToken": "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA",
  "expiresAt": "2026-11-11T10:00:00Z"
}
```

- `playerId` 是服务端生成的不透明身份标识，客户端保存、比较即可，不能拿它冒充身份或申请恢复。
- `accessToken` 是秘密凭据，由 SecureRandom 产生 32 字节并作 URL-safe Base64 无填充编码；当前为 43 个字符。持有者可代表这个访客，不能将它写入公共日志。B02.1 只提供服务端内部校验方法，没有 HTTP token 校验接口。
- `expiresAt` 是 UTC RFC 3339 字符串，可有 1–9 位小数秒。客户端解析实际返回值；服务器在 `now >= expiresAt` 时拒绝 token，不作滑动续期。

## 常见错误及请求体上限

错误响应沿用 JSON 与 `no-store`，仅有 `code`、`message`。客户端按稳定的 `code` 分支，不依赖 message 的逐字文本。下列五个样例与当前实现的错误体一致：

缺失/错误类型/未知或重复字段、非对象、畸形 JSON：HTTP 400。

```json
{"code":"INVALID_REQUEST","message":"请求体必须是仅含字符串 nickname 的 JSON 对象"}
```

昵称不合法（含 Emoji、内部空白、其他符号或长度超限）：HTTP 400。

```json
{"code":"INVALID_NICKNAME","message":"昵称需为 1–20 个 Unicode 码点，仅限汉字、英文字母、数字和下划线"}
```

超过 1024 字节：HTTP 413。

```json
{"code":"REQUEST_TOO_LARGE","message":"请求体不能超过 1024 字节"}
```

媒体类型缺失、不支持或声明非 UTF-8 字符集：HTTP 415。

```json
{"code":"UNSUPPORTED_MEDIA_TYPE","message":"请使用 application/json 请求体"}
```

回收后仍满容量：HTTP 503。

```json
{"code":"SESSION_CAPACITY_EXCEEDED","message":"会话容量已满，请稍后重试"}
```

非法字段类型示例（预期 400）：

```sh
curl --silent --show-error -i http://127.0.0.1:8080/api/v1/sessions \
  -H 'Content-Type: application/json' --data-binary '{"nickname":42}'
```

Emoji 昵称示例（预期 400 / `INVALID_NICKNAME`；换成 `飞行 员` 也拒绝）：

```sh
curl --silent --show-error -i http://127.0.0.1:8080/api/v1/sessions \
  -H 'Content-Type: application/json' --data-binary '{"nickname":"飞行员🚀"}'
```

超过上限的有效 JSON 示例（16 字节基础对象加 1009 个空格，预期 413）：

```sh
python3 -c 'import sys; sys.stdout.buffer.write(b"{\"nickname\":\"A\"}" + b" " * 1009)' |
  curl --silent --show-error -i http://127.0.0.1:8080/api/v1/sessions \
    -H 'Content-Type: application/json' --data-binary @-
```

昵称长度与请求体大小分别判断：20 个 `𠮷` 是 20 个码点、40 个 UTF-16 代码单元、80 个 UTF-8 字节，紧凑请求体为 95 字节，可成功；21 个 `𠮷` 的请求体虽未超 1024 字节，仍因昵称过长返回 400。单个汉字加 JSON 尾部空白也可能让请求体超限并返回 413。

上限按完整实际请求体字节数计算，包括空白与转义字符。1024 字节可继续校验，1025 字节即拒绝；不能用 Java 字符数判断。分块传输且没有 Content-Length 时仍受限。错误优先级为字节上限 → 媒体类型 → JSON/字段结构 → 昵称 → 容量；所有拒绝路径都不登记新会话。

## 当前身份边界

会话仅在当前服务进程内有效，服务重启会丢失，多个实例也不共享身份。昵称不是账号，重复 POST 不幂等；响应丢失后重试可能另建身份。当前不支持长期身份、主动续签或断线恢复凭据。

未来 token 到期不能仅凭会话回收就强制销毁已认证的进行中权威战场，但过期 token 不能用于新连接鉴权。本轮没有 WebSocket Handler、房间或战场；续签和恢复凭据由 B02.2/B09 后续单独设计并经双方审核。

## Android 地址

- 同一台 Mac 的 Android 模拟器访问宿主机时，用 `http://10.0.2.2:8080`；模拟器里的 `localhost` 指向模拟器自身。
- 局域网真机使用服务端电脑在两机可达网络上的地址，不能使用真机的 localhost 或模拟器专用地址。仅在受信任的调试网络把服务绑定到 Mac 的实际 LAN 地址，例如 `SERVER_ADDRESS=192.168.1.23 ./gradlew bootRun`（把示例地址替换为本机地址），先验证设备能访问健康接口，并检查防火墙、校园网客户端隔离。
- 共享环境使用 HTTPS；未来 WebSocket 使用 WSS。未修改 Android 源码，未进行模拟器/真机连接、明文网络策略或双端验收。

## 后端自动验证

从仓库根目录执行：

```sh
(cd game-server && ./gradlew clean test build --no-daemon --console=plain)
```

测试报告为 `game-server/build/reports/tests/test/index.html`。真实嵌入式 HTTP 测试会启动只监听回环地址的随机端口；MockMvc 不替代这组测试。逐项矩阵对应和实际结果见 [源码学习导航](B02_1_SOURCE_GUIDE.md#验收矩阵与实际结果)。
