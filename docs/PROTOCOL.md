# 联机与排行榜协议草案

协议版本为 `1`，尚待双方评审。按会话与房间、战场与恢复、成绩三批确认后再实现对应部分。当前 B02.1 分支已提供 `GET /actuator/health` 与 `POST /api/v1/sessions`；后端实现和本地测试结果不代表协议获双方批准。

## C05a 访客会话契约提案

本节是 B02.1 的最小前置改稿，**后端已认可下述既有规则，等待 Android 审核；B02.1 已先行实现并通过本地测试**。基线为 `7124539f094001ff28c4b949549fd6372c4c300c`，沿用 [Draft PR #9](https://github.com/kun520c/aircraft-war-android/pull/9)。2026-11-11 用户在本任务中转述后端负责人已认可初稿 `72c4aa113c655a147750fde3325f7f099117f729` 的 nickname 校验、HTTP 201/400/415/503、32 字节随机 token、固定 2 小时有效期及每进程 10,000 个有效会话的初始容量上限；这份单方认可不等于双方确认。

本轮按任务要求补充 1 KiB 请求体上限、413 错误、连接到期边界和测试矩阵，仍须由 Android 审核，并由双方针对最终改稿记录审核人、对应提交 SHA、结论和评审链接。PR 保持 Draft。2026-11-11 后端负责人因 Android 队友暂不参与开发，授权在待审契约上先行实现 B02.1，以独立 Draft stacked PR 指向本契约分支；这不改变公共协议尚未 Android 审核的状态，不允许自动合并或冻结协议。本节不确认后文完整的 WebSocket、房间、恢复或成绩契约，也不预先设计续签接口。

### 请求与昵称

- 沿用 `POST /api/v1/sessions`，无需已有身份或 token。请求使用 UTF-8 JSON，`Content-Type: application/json`（可带 `charset=UTF-8`）。
- 请求体上限为 **1 KiB（1024 字节）**，按服务器实际读取的请求体字节数判断，包括 JSON 标点、转义序列及首尾空白，不包括 HTTP 请求头或分块传输的分块元数据。不能按 Java 字符串长度、Unicode 码点数或解析后的昵称长度判断，也不能仅信任 `Content-Length`；缺少长度声明或采用分块传输时仍受限制。
- 恰好 1024 字节可继续后续校验，超过 1024 字节返回 **413 / `REQUEST_TOO_LARGE`**，不创建会话。在 JSON 解析前有界读取，读到第 1025 个请求体字节即可拒绝，不为测长度将完整超大请求读入内存。
- 请求体是只含一个 `nickname` 字段的 JSON 对象，字段必须出现一次且为字符串。缺失、`null`、错误类型、未知字段（包括客户端 `playerId` / `accessToken`）、重复字段、空请求体、非对象或畸形 JSON 均拒绝，不将数字等类型自动转成字符串。
- 先拒绝原始昵称中的控制字符 `U+0000–U+001F`、`U+007F–U+009F`，包括首尾的制表符和换行；拒绝未配对的 UTF-16 代理项。去除首尾空白后，长度为 **1–20 个 Unicode 码点**，不按 UTF-16 长度或可见字形计数。
- 本提案的可去除空白范围明确为 `U+0020`、`U+00A0`、`U+1680`、`U+2000–U+200A`、`U+2028–U+2029`、`U+202F`、`U+205F`、`U+3000`。该集合与 Java 21 的 `Character.isSpaceChar()` 一致；内部空白一律拒绝，不做大小写转换或 Unicode 规范化。
- 去除首尾空白后仅允许**汉字、英文字母 `A–Z/a–z`、数字 `0–9` 和下划线 `_`**。汉字采用 Java 21 / Unicode 15.0 的 `Script=Han` 且 `General_Category=Lo`（文字）集合，含扩展区汉字；不放行 Han 中的独立部首、迭代符号和数字符号（例如 `⼀`、`々`、`〇`）。后端可用 `[\p{IsHan}&&\p{Lo}]` 表示汉字集合，避免维护字符范围。Emoji、标点、组合重音、全角英文/数字、其他文字和特殊符号均拒绝。`𠮷` 是合法汉字，计 1 个码点、2 个 UTF-16 代码单元；`🚀` 即使只有 1 个码点也非法。
- 保存去除首尾空白后的昵称。昵称仅用于显示，不是身份主键；同名或重复提交请求，每次成功都创建独立身份与凭据。此接口不承诺幂等重试，响应丢失后重试可能另建会话。

### 成功响应与凭据

- 返回 **HTTP 201 Created**、`Content-Type: application/json` 和 `Cache-Control: no-store`。响应体只含非空字符串 `playerId`、`accessToken`、`expiresAt`，不套用 WebSocket 信封。
- `playerId` 由服务端生成，为不透明身份标识。客户端只保存和比较，不解析其结构；它不是秘密，也不能单独用于鉴权。禁止用客户端指定的 ID、昵称或旧 ID 恢复身份。
- `accessToken` 是持有即能代表该访客的不透明秘密凭据。后端已认可的方案为 `SecureRandom` 生成 **32 字节**随机值，经 URL-safe Base64 编码且不补 `=`（43 个字符）。不使用 JWT，不从昵称、时间或 `playerId` 推导；不能覆盖已有会话，生成冲突时重新生成。
- `expiresAt` 是服务端登记会话时刻加有效期得到的绝对时间，使用 UTC RFC 3339 字符串：`YYYY-MM-DDTHH:mm:ss[.fraction]Z`，可省略小数秒，存在时为 1–9 位。客户端须解析为时间，不把它当整数时间戳，也不依赖固定小数位数；以服务端判断为准。
- 初始有效期为后端已认可的固定 **2 小时**，由服务端正时长配置管理，签发后不因校验或使用而顺延。每个响应给出自己的实际到期时间，客户端不得硬编码两小时。共享环境使用 HTTPS，后续握手使用 WSS；日志不得记录完整 token 或完整签发响应。

### 进程内身份、过期与容量

- 本阶段仅支持单进程内会话；服务重启即丢失全部会话，旧 token 此后无效。有效 token 在当前进程内可查回原身份；丢失或过期后再次创建得到新身份，不承诺跨服务重启恢复、长期个人历史归属或跨实例识别。
- 服务端提供供后续握手调用的内部 token 校验服务，不新增 HTTP 校验接口。空、未知或过期 token 均不能获得可信身份；已登记且 `now < expiresAt` 时才返回该会话的不可变玩家身份。`now == expiresAt` 和之后都无效。采用可注入的 `Clock`，返回值不得暴露可变存储或 token 索引。
- 后端已认可的初始容量配置为每进程 **10,000** 个有效（未过期）会话，由正整数配置管理；**初始上限不代表已通过压测，也不表示支持 10,000 个并发 WebSocket 对局**。创建前回收过期条目，再原子地完成容量判断与登记；校验命中过期条目也将其移除。无流量时可延迟回收，但存储条目总量不得突破上限，不能挤掉仍有效的会话。
- 并发创建不能用 `ConcurrentHashMap.size()` 后单独 `put()` 充当原子容量控制；后续实现需使用覆盖回收、容量判断和登记的同步方式。不为每个会话新建线程或定时任务。若回收后仍满，返回约定的 503，不登记本次身份或凭据。
- **token 到期不意味着强制中断已经认证的进行中 WebSocket 对局，但过期 token 不能用于任何新连接鉴权，包括断线后的新连接。** 已认证连接中的可信玩家身份与会话凭据的生命周期分别管理；会话条目回收本身不触发进行中对局关闭。此边界不承诺其他连接状态的无限有效，也不取消正常的对局结束、断线或超时处理。
- B02.1 只负责本接口的 token 创建、内部校验和过期回收，不实现 WebSocket 到期处置或续签。主动续签、断线恢复凭据及其接口由 **B02.2/B09** 阶段单独设计并经双方审核；不允许临时放行过期 token，或以客户端提供的 `playerId` 代替恢复凭据。长期身份也留待后续契约。B02.1 不实现 WebSocket Handler、心跳、房间、数据库或 Redis，不修改 Core / Android 公共接口。

### HTTP 错误

本接口下列错误返回 `Content-Type: application/json`、`Cache-Control: no-store`，体中只有字符串 `code` 与 `message`。`code` 是客户端分支依据，`message` 是可读说明，不保证逐字不变；错误体不回显昵称、token、堆栈或内部异常。它们独立于后文的 WebSocket `ERROR`，不带 `requestSeq`。

- **400 / `INVALID_REQUEST`**：JSON、请求对象或字段结构/类型不符合上述约定。
- **400 / `INVALID_NICKNAME`**：字符串昵称含控制字符、未配对代理项，或去除首尾空白后不在 1–20 码点范围内、含允许集合之外的字符（含内部空白）。
- **413 / `REQUEST_TOO_LARGE`**：实际请求体超过 1024 字节；在解析、创建身份或登记会话前拒绝，不返回凭据。
- **503 / `SESSION_CAPACITY_EXCEEDED`**：合法请求到达时，回收后容量仍满。不承诺固定可重试时刻，不返回凭据。
- **415 / `UNSUPPORTED_MEDIA_TYPE`**：缺少或不支持请求的媒体类型。

校验顺序为请求体字节上限、媒体类型、JSON 及字段结构、昵称内容、容量。同一请求同时存在多个问题时，按此顺序返回首类错误：超限请求即使媒体类型错误、JSON 畸形、昵称非法或容量已满也返回 413；未超限但媒体类型错误返回 415；未超限且媒体类型正确的非法输入即使遇到满容量也返回 400。

### 会话 JSON 样例

这些是待审联调数据，不是已运行的接口结果。示例 token 是人为构造的无效占位值，不能作为生产随机值或真实凭据使用。

正常请求：`POST /api/v1/sessions`，`Content-Type: application/json`；保存的昵称为 `飞行员_A01`。

```json
{"nickname":"  飞行员_A01  "}
```

成功响应：HTTP 201；假设登记时刻为 `2026-11-11T08:00:00Z`、有效期为初始配置 2 小时。两个 ID 的具体格式不构成身份生成规则。

```json
{
  "playerId": "guest-example-a",
  "accessToken": "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA",
  "expiresAt": "2026-11-11T10:00:00Z"
}
```

再次提交相同请求的成功响应：HTTP 201，身份与凭据独立；示例也展示小数秒。

```json
{
  "playerId": "guest-example-b",
  "accessToken": "BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBA",
  "expiresAt": "2026-11-11T10:00:00.123Z"
}
```

非法昵称请求（JSON 合法，字符串内含换行）：

```json
{"nickname":"飞行\n员"}
```

以下 Emoji 昵称同样返回下述 400；内部空格（如 `飞行 员`）也非法：

```json
{"nickname":"飞行员🚀"}
```

响应：HTTP 400。

```json
{"code":"INVALID_NICKNAME","message":"昵称需为 1–20 个 Unicode 码点，仅限汉字、英文字母、数字和下划线"}
```

错误字段类型请求（不得转换成字符串）：

```json
{"nickname":42}
```

响应：HTTP 400。缺失/空值字段、未知字段或畸形请求也使用此错误码。

```json
{"code":"INVALID_REQUEST","message":"请求体必须是仅含字符串 nickname 的 JSON 对象"}
```

畸形请求示例（故意缺少结尾，不是合法 JSON），同样返回上述 HTTP 400 / `INVALID_REQUEST`：

```text
{"nickname":
```

容量耗尽时的合法请求：

```json
{"nickname":"候补飞行员"}
```

响应：HTTP 503，未创建会话。

```json
{"code":"SESSION_CAPACITY_EXCEEDED","message":"会话容量已满，请稍后重试"}
```

将正常请求以 `Content-Type: text/plain` 发送时，响应为 HTTP 415：

```json
{"code":"UNSUPPORTED_MEDIA_TYPE","message":"请使用 application/json 请求体"}
```

请求体边界样例的基础 JSON 如下，紧凑 UTF-8 编码且不带换行时是 16 字节：

```json
{"nickname":"A"}
```

在末尾添加 1008 个 ASCII 空格即为 1024 字节，在其他条件合法且容量可用时返回 HTTP 201；添加 1009 个空格即为 1025 字节，返回 HTTP 413，未创建会话。尾部空格属于请求体，JSON 解析后仍是同一个合法昵称。可用以下片段精确构造测试输入，避免复制文档时的换行影响计数；这段代码不发送请求，也不是生产实现。

```python
base = b'{"nickname":"A"}'
body_1024 = base + b' ' * 1008
body_1025 = base + b' ' * 1009
utf8_body_1025 = '{"nickname":"飞"}'.encode('utf-8') + b' ' * 1007
assert len(body_1024) == 1024
assert len(body_1025) == len(utf8_body_1025) == 1025
```

第三份输入的 Java 字符数只有 1023，但实际 UTF-8 请求体为 1025 字节，也必须返回 HTTP 413。超限响应沿用统一错误体和响应头：

```json
{"code":"REQUEST_TOO_LARGE","message":"请求体不能超过 1024 字节"}
```

### B02.1 开发验收测试矩阵

以下编号用于后续实现 PR 对照测试和结果，**下列为开发验收要求，B02.1 已完成的本地验证见 [源码学习导航](server/B02_1_SOURCE_GUIDE.md#验收矩阵与实际结果)，不代表 Android 或跨端验收**。每项按“输入或操作 → 预期；验证层”描述。除用例明确改变的条件外，HTTP 请求使用正确媒体类型、请求体不超过上限、容量可用；时钟固定、存储按用例隔离。所有拒绝路径都须验证没有新增身份/凭据登记，不能只断言状态码。

#### 请求结构与字节上限

- **R01**：仅含字符串 `nickname` 的合法对象 → HTTP 201，正常登记；HTTP 测试。
- **R02**：缺失字段、`null`、数字、布尔值、数组、对象类型的 nickname → 400 / `INVALID_REQUEST`，不自动转成字符串；参数化 HTTP 测试。
- **R03**：未知字段（含 `playerId` / `accessToken`）或重复 nickname 字段 → 400 / `INVALID_REQUEST`；使用原始 JSON 字节，避免测试序列化器预先去重。
- **R04**：空请求体、顶层 `null`/数组/标量、畸形 JSON、连续两个 JSON 对象 → 400 / `INVALID_REQUEST`；HTTP 测试。
- **R05**：上述合法基础对象分别补空格至 1023、1024、1025 字节 → 前两份 201，后一份 413 / `REQUEST_TOO_LARGE`；真实字节输入的 HTTP 测试。
- **R06**：上述中文输入为 1023 个 Java 字符、1025 个 UTF-8 字节 → 413；同一昵称的原始 UTF-8 与 `\uXXXX` 转义表示分别按发送字节数判断，不按解码后的字符串长度；HTTP 测试。
- **R07**：缺少 `Content-Length` 或分块传输，分块累计跨过 1024 字节 → 与带长度声明时相同地拒绝；恰好 1024 字节继续正常校验。使用嵌入式服务器和流式 HTTP 客户端验证实际读取，不能仅靠 MockMvc 的已缓冲字符串证明此项。
- **R08**：超长输入流 → 在识别第 1025 个请求体字节时拒绝，不继续为了计算长度缓冲整个输入；用计数输入流验证应用层有界读取，并用 R07 验证 HTTP 响应。

#### 昵称

- **N01**：合法汉字、英文、数字、下划线及混合昵称，去除首尾空白后长度 1、20 码点 → 成功；空串、全空白、21 个合法码点 → 400 / `INVALID_NICKNAME`；参数化校验及 HTTP 测试。
- **N02**：20 个扩展区汉字 `𠮷`（40 个 UTF-16 代码单元、80 个 UTF-8 字节）→ 成功，21 个 → 拒绝；1、20、21 个 `🚀`、组合重音 `é`、标点、全角英文/数字、其他文字及 Han 符号 `⼀` / `々` / `〇` → 拒绝。保留码点与字节的区别，不能用 Emoji 作为合法边界样例。
- **N03**：逐一覆盖本节列明的 19 种首尾空白 → 去除后保存；相同字符出现在内部 → 拒绝；英文大小写原样保存，不做 Unicode 规范化。验证 `Character.isSpaceChar()` 与约定集合等价，不改用集合不同的 `strip()`；校验及 HTTP 测试。
- **N04**：控制字符出现在首部、中部或尾部，包括制表符、换行及 `U+0085` → 400 / `INVALID_NICKNAME`，不得先去空白而放行；参数化 HTTP 测试。
- **N05**：未配对的高/低代理项 → 400 / `INVALID_NICKNAME`；合法代理对仅在表示允许的汉字时接受并按一个码点处理（如 `\ud842\udfb7` → `𠮷`）；表示 Emoji 的代理对仍拒绝；用 JSON 转义构造输入。

#### HTTP 与身份凭据

- **H01**：成功 → 201，仅有非空字符串 `playerId`、`accessToken`、`expiresAt`；token 为 43 个 URL-safe 字符且无 `=`，解码后 32 字节；HTTP 测试与安全随机源实现检查，不以格式测试代替不可预测性检查。
- **H02**：相同昵称连续创建两次 → 不同身份和 token；每个 token 只能解析到自己的玩家，返回值不可变且不暴露可变存储；HTTP 与服务测试。
- **H03**：覆盖 400 两类错误、413、415、503 → 状态码与本节 code 一致，错误体仅含字符串 code/message，不回显请求或凭据；所有 201 和约定错误响应均有 JSON 类型与 `Cache-Control: no-store`。不按 message 的逐字文本分支；HTTP 测试。
- **H04**：请求体超限同时遇到错误媒体类型/畸形 JSON/非法昵称/满容量 → 413；未超限且缺少或错误媒体类型 → 415；媒体类型正确、未超限且非法输入遇到满容量 → 400；完全合法但满容量 → 503；参数化 HTTP 优先级测试。
- **H05**：保留现有 `GET /actuator/health` → 200 且 `status=UP`；沿用现有测试，不削弱断言。

#### 时间与 token 校验

- **T01**：注入固定 Clock 创建 → 初始配置下 `expiresAt = 登记时刻 + 2 小时`；使用另一正时长配置创建 → 按配置计算。覆盖整秒及带小数秒的时刻，响应可按 UTC RFC 3339 解析且以 `Z` 结尾，小数秒省略或为 1–9 位；服务与 HTTP 测试。
- **T02**：分别在 `expiresAt - 1 ns`、`expiresAt`、`expiresAt + 1 ns` 校验 → 仅第一个有效；每个边界使用独立会话或独立 fixture，防止先回收导致测试失真；可控时钟服务测试。
- **T03**：在有效期内反复校验/使用 → 原 expiresAt 不变，到期仍拒绝；不滑动续期，不依赖真实等待；服务测试。
- **T04**：空/未知 token、在新存储实例中校验旧 token（模拟进程重启）→ 拒绝；不能通过 nickname 或 playerId 查回并冒用身份；服务测试。
- **T05**：校验命中过期条目 → 拒绝并回收，重复校验仍拒绝；有效 token 返回对应不可变玩家身份；服务测试。此项不测试关闭 WebSocket。

#### 并发容量与回收

- **C01**：固定时钟，容量设为小值 `C`，`N > C` 个合法创建经屏障同时开始 → 恰好 C 个成功，其余为容量耗尽，无重复身份/凭据、无超额登记；服务并发测试及容量错误的 HTTP 映射测试。
- **C02**：预置 C−1 个有效会话，多个创建争抢最后一个名额 → 恰好一个成功，已有有效 token 仍可校验，不挤掉旧会话；同步屏障与全部任务结果断言。
- **C03**：存储满后推进 Clock 使会话过期，再并发创建 → 回收后可再次容纳 C 个，旧 token 全部拒绝；同样冻结时间并收集全部结果。
- **C04**：混合有效与过期条目，并发执行过期校验回收和创建 → 不重复释放容量、不超限，有效会话身份不变；用屏障/锁闩控制交错，不用长时间 `Thread.sleep`。
- **C05**：默认容量配置为 10,000；改为小正整数后 C01–C04 按新容量生效；容量及有效期的零/负值配置不能启动为无限制存储。配置验证与小容量测试不等于 10,000 会话的负载或压力测试。

后续 B02.2/B09 另行验收：已经认证的进行中对局不会仅因 token 到期而被强制中断，过期 token 发起的新连接鉴权被拒绝；主动续签和断线恢复使用双方后续确认的凭据契约。上述 WebSocket 验收不列入 B02.1 已实现或通过的范围。

### 审核状态与待确认事项

1. 后端已决定将昵称收窄为本节汉字/ASCII 字母/数字/下划线集合，201/400/415/503、32 字节随机 token、固定 2 小时有效期和初始 10,000 容量保留；等待 Android 审核完整规则及样例，不把后端单方认可写成双方通过。
2. 本轮 1024 字节上限、413 / `REQUEST_TOO_LARGE`、错误优先级、有界读取与缺少长度/分块输入的行为，以及上述测试矩阵，须在最终改稿中共同确认。
3. 完整请求结构、成功字段、UTC `Z` 和小数秒范围、响应头、进程内身份及重试可能另建身份的边界一同接受 Android 审核；后续实现记录配置键，10,000 初始值不具有压测结论。
4. 确认“token 到期不强制中断已认证的进行中对局、但拒绝新连接鉴权”的边界。主动续签与断线恢复凭据在 B02.2/B09 阶段单独设计并经双方审核，不在 C05a 或 B02.1 提前新增接口。

双方对最终提交记录确认前，继续维护现有 Draft PR #9；按上述后端先行决策另开 B02.1 Draft stacked PR，不把 C05a 状态改成双方批准或已完成。文档样例和链接检查不能代替本节开发验收测试矩阵。

## 连接与房间

1. 客户端通过 `POST /api/v1/sessions` 获取访客会话，具体请求、响应和当前身份边界见 [C05a 提案](#c05a-访客会话契约提案)。两名玩家分别建立会话，服务端以 `playerId` 识别玩家。在线成绩接入前，双方仍须单独确认同一安装跨重启恢复原身份的凭据保存、续签及过期策略，保障个人历史和补传仍属于原玩家；C05a 不提供这项能力。
2. 客户端连接 `/ws/v1/battle`，握手带 `Authorization: Bearer <accessToken>`。服务端从会话确定身份，再校验房间成员资格。共享环境使用 HTTPS/WSS，令牌放请求头并从日志脱敏。
3. 房间码 `roomId` 是服务端生成的不透明字符串，容量为 2。创建者是房主。房间按 `WAITING → RUNNING → FINISHED → CLOSED` 推进，等待阶段可直接关闭。仅 `WAITING` 接收新成员，双方在线且准备后仅房主可开始。等待时房主离开则关闭，另一人离开则释放名额并重置房主的准备状态。掉线超过保留期按离开处理。
4. 每次开局生成唯一 `matchId`，一房一局。主动离开或掉线超时由房间执行者结束正在进行的对局；`FINISHED` 在结果保留期后关闭并回收。心跳间隔、超时、重连与结果保留期由双方在实现前确定，前三项通过 `ROOM_STATE` 下发。

## WebSocket 消息信封

每条消息是 UTF-8 JSON 对象，下列键均存在。

- `version` 是整数，当前为 `1`。
- `type` 是大写字符串，业务字段放在对象 `payload` 中，无业务字段时为 `{}`。
- `roomId` 是房间码。创建、房间外心跳和未知房间的错误返回 `null`；加入或重连填入目标房间码。
- `playerId` 是服务端分配的字符串。上行固定为 `null`；下行仅在事件指向某个玩家时填写，房间广播为 `null`。
- `seq` 是每条连接按方向分别递增的正整数，从 1 开始。新连接重新计数，重复或过期的上行消息拒绝。单个操作的错误回包可用 `payload.requestSeq` 关联原请求。
- `tick` 是非负整数，从初始战场状态 0 开始，随服务端快照、战斗事件与结束结果下发。上行和房间管理消息为 `null`。序号、步数和毫秒时间戳均限于 JSON 安全整数范围。

## 上行消息

- `CREATE_ROOM` 的 `difficulty` 取 `EASY`、`MEDIUM`、`HARD`。初始难度随房间建立，协作 Boss 联调用 `MEDIUM` 或 `HARD`。
- `JOIN_ROOM` 使用信封中的房间码，`READY` 的 `ready` 为布尔值，`START_GAME` 和 `LEAVE_ROOM` 无业务字段。
- `MOVE_INPUT` 携带当前 `matchId` 与有限数值 `targetX`、`targetY`，表示目标逻辑坐标。服务端校验范围、移动速度及消息频率，按逻辑步应用输入。射击随共享规则自动推进。
- `ACTION_INPUT` 携带当前 `matchId` 与 `action` 字符串。初版为 `DASH`，服务端按玩家当前状态与冷却决定是否执行。
- `PING` 无业务字段，服务端以 `PONG` 回传 `requestSeq` 和 `serverTimeMs`。`RESUME` 携带信封房间码，无业务字段。

## 下行消息

- `ROOM_STATE` 携带 `state`、`difficulty`、`hostPlayerId`、`matchId`（开局前为 `null`）、`members`、`heartbeatIntervalMs`、`heartbeatTimeoutMs` 和 `reconnectGraceMs`。成员项包含 `playerId`、`nickname`、`ready` 和 `connected`。房间状态或成员状态变化时发送。
- `PLAYER_JOINED` / `PLAYER_LEFT` 携带 `nickname`，信封标记成员身份。`GAME_STARTED` 携带 `matchId`、`worldWidth`、`worldHeight` 和 `tickMs`，重连时可作为当前对局的元数据再次发送。
- `SNAPSHOT` 是完整战场状态，携带 `matchId`、`players`、`enemies`、`bullets`、`props` 和 `boss`。每个实体有稳定的 `entityId` 与中心坐标 `x`、`y`，ID 在同一对局内唯一且不复用。玩家项另含 `playerId`、`hp`、`maxHp`、`score`；同一玩家可用 `playerId` 跨连接识别。其余实体含 `kind`，敌机与 Boss 含 `hp`、`maxHp`。子弹携带创建它的 `ownerEntityId`，即使发射者已销毁也保留归属，`ownerPlayerId` 在敌弹上为 `null`。Boss 单独列出，无 Boss 时为 `null`。客户端按当前 `matchId` 及递增的 `tick` 应用快照。
- `GAME_EVENT` 携带 `matchId`、`eventId`、`eventType`、`entityId`，用于命中、Boss 出场或击毁、道具等音画效果。客户端按 `matchId + eventId` 去重；血量、得分与 Boss 状态以快照为准。
- `GAME_ENDED` 携带 `matchId`、`reason`、`ranked`、`results`（每项含 `playerId`、`score`）和 `endedAtMs`。客户端按 `matchId` 幂等展示。结果表示权威结算完成，榜单以数据库提交后的查询结果为准。
- `ERROR` 携带稳定的 `code`、可读的 `message`、`requestSeq`（无关联时为 `null`）。初稿错误码包括 `UNSUPPORTED_VERSION`、`UNAUTHENTICATED`、`NOT_IN_ROOM`、`ROOM_FULL`、`INVALID_STATE`、`INVALID_INPUT`、`STALE_SEQ` 和 `RESUME_EXPIRED`。对局不匹配返回 `INVALID_STATE`，未知消息或畸形 JSON 返回 `INVALID_INPUT`，版本不兼容时终止连接。

## 战场与结算提案

- 逻辑坐标原点在左上，x 向右、y 向下；以桌面 `512 × 768` 和 `40 ms` 固定步作为评审起点。房间每步按确定顺序消费输入、推进共享规则并生成不可变状态。双方按 `matchId + tick` 对照战场。快照频率可低于逻辑步频率，限流和广播节奏在 C04/C05 确认。
- 服务端按造成最后一次有效伤害的玩家归属击毁分数。同一步两人命中按核心定义的稳定处理顺序结算，敌机和 Boss 的死亡仅触发一次；同一玩家的击毁分数、升级分数等按对应规则累加。拟以两人累计分数触发协作 Boss，Android 可实时展示各自的分数与最终结果。团队成败和个人贡献由同一权威对局产生。
- 联机结束条件拟为普通/困难击毁首个 Boss（`BOSS_DEFEATED`）、两人均失去战斗能力（`ALL_PLAYERS_DOWN`）、简单模式达到约定时限（`TIME_LIMIT`）、主动离开（`PLAYER_LEFT`）或掉线超期（`RECONNECT_TIMEOUT`）。前两类与正常时限结束可进入榜单，退出/超期保留历史但不计排名。条件、分数归属、时限及异常场次资格须在 B07 前评审，单机沿用原结算规则。

## 重连和去重

- 保留期内使用同一玩家身份建立新连接并发送 `RESUME`。新连接仍须使用有效鉴权凭据，不能放行过期 token；主动续签及断线恢复凭据由 B02.2/B09 单独设计并经双方审核，C05a/B02.1 不提供这条路径。token 到期本身不强制中断已认证的进行中对局。服务端在房间循环中核验身份、接管成员连接并使旧连接及其待处理输入失效。掉线期间战场继续推进，离线玩家保留飞机与分数，停止采纳其输入及自动射击。
- 恢复方依次收到 `ROOM_STATE`，若在 `RUNNING` 再收到该局的 `GAME_STARTED` 和当前全量 `SNAPSHOT`，若已 `FINISHED` 则收到保留的 `GAME_ENDED`。过期或房间回收返回 `RESUME_EXPIRED`。客户端接管新连接后清除旧快照及插值缓存，以全量快照重建渲染，随后发送新的操作意图；旧连接的输入和音画事件无需重放。
- 房间执行者在应用输入时复核连接归属、当前 `matchId` 和可操作状态。连接 `seq` 只用于同一连接的去重，比分和成绩由对局标识关联。

## JSON 示例

房主创建普通难度房间，上行第一条消息。

```json
{"version":1,"type":"CREATE_ROOM","roomId":null,"playerId":null,"seq":1,"tick":null,"payload":{"difficulty":"MEDIUM"}}
```

双方准备后服务端广播房间状态，以下为其中一条连接的消息。示例中的时间值用于联调。

```json
{
  "version": 1,
  "type": "ROOM_STATE",
  "roomId": "K7P2XZ",
  "playerId": null,
  "seq": 5,
  "tick": null,
  "payload": {
    "state": "WAITING",
    "difficulty": "MEDIUM",
    "hostPlayerId": "player-1",
    "matchId": null,
    "members": [
      {"playerId":"player-1","nickname":"Pilot A","ready":true,"connected":true},
      {"playerId":"player-2","nickname":"Pilot B","ready":true,"connected":true}
    ],
    "heartbeatIntervalMs": 5000,
    "heartbeatTimeoutMs": 15000,
    "reconnectGraceMs": 30000
  }
}
```

房主开局后服务端广播对局元数据。

```json
{"version":1,"type":"GAME_STARTED","roomId":"K7P2XZ","playerId":null,"seq":7,"tick":null,"payload":{"matchId":"match-42","worldWidth":512,"worldHeight":768,"tickMs":40}}
```

开局后发送移动意图，服务端决定实际位置。

```json
{"version":1,"type":"MOVE_INPUT","roomId":"K7P2XZ","playerId":null,"seq":4,"tick":null,"payload":{"matchId":"match-42","targetX":280.5,"targetY":620}}
```

服务端广播逻辑步 184 的状态，两名玩家共享同一 Boss。

```json
{
  "version": 1,
  "type": "SNAPSHOT",
  "roomId": "K7P2XZ",
  "playerId": null,
  "seq": 99,
  "tick": 184,
  "payload": {
    "matchId": "match-42",
    "players": [
      {"playerId":"player-1","entityId":"e-1","x":280,"y":620,"hp":920,"maxHp":1000,"score":40},
      {"playerId":"player-2","entityId":"e-2","x":360,"y":640,"hp":850,"maxHp":1000,"score":60}
    ],
    "enemies": [],
    "bullets": [
      {"entityId":"e-22","kind":"HERO_BULLET","x":280,"y":600,"ownerEntityId":"e-1","ownerPlayerId":"player-1"}
    ],
    "props": [],
    "boss": {"entityId":"e-21","kind":"BOSS","x":240,"y":125,"hp":150,"maxHp":180}
  }
}
```

重连后用新连接的序号请求恢复。联机操作仍以服务端返回的当前对局为准。

```json
{"version":1,"type":"RESUME","roomId":"K7P2XZ","playerId":null,"seq":1,"tick":null,"payload":{}}
```

两端收到同一份结算，以下为其中一条连接的消息。

```json
{
  "version": 1,
  "type": "GAME_ENDED",
  "roomId": "K7P2XZ",
  "playerId": null,
  "seq": 122,
  "tick": 230,
  "payload": {
    "matchId": "match-42",
    "reason": "BOSS_DEFEATED",
    "ranked": true,
    "results": [{"playerId":"player-1","score":140},{"playerId":"player-2","score":60}],
    "endedAtMs": 1794224000000
  }
}
```

## 在线成绩 REST 边界

- `GET /api/v1/leaderboards?mode=COOP&difficulty=MEDIUM&page=0&size=20` 查询榜单。模式取 `SOLO` 或 `COOP`，按得分降序、完成时间升序和记录 ID 稳定排序，仅包含可排名记录。
- `GET /api/v1/me/matches?page=0&size=20` 查询已鉴权玩家的历史战绩。记录含对局 ID、难度、模式、得分、完成时间及成绩来源。跨设备比较通过共同榜单完成。
- `POST /api/v1/scores/solo` 接收单机 `clientMatchId`、`difficulty`、`score` 和 `finishedAtMs`。Android 首次保存时生成对局标识，断网或提交失败重试仍使用相同标识和内容。服务端按 `playerId + clientMatchId` 幂等写入，校验字段范围并拒绝同键异内容。补传前须恢复原提交身份。
- `COOP` 成绩由服务端内部按 `matchId + playerId` 写入，两名成员的记录在同一数据库事务提交。战场循环外用同一份不可变结算重试；单机上报接口只接受 `SOLO` 来源。对局结束、榜单记录及本地成绩的重试互相独立。

单机补传请求体示例。同一玩家重试时复用这份请求体。

```json
{"clientMatchId":"solo-local-42","difficulty":"MEDIUM","score":240,"finishedAtMs":1794224000000}
```

## 版本记录

- `v1` 初始草案定义身份、房间、输入、快照、事件、重连和榜单边界。开始实现前双方确认坐标、节奏、长度限制和错误语义。协议变更与 JSON 样例同 PR 审核；冻结后的不兼容变更递增协议版本。
- `v1` 任务书同步草案（2026-11-09）拟新增输入 `matchId`、玩家实体 `entityId`、房间 `matchId`、事件对局标识和结算 `ranked`，并明确重连接管及成绩归属。变更会影响旧草案的模拟客户端。双方须评审字段、示例和结算规则后再冻结首版。
- `v1` C05a 会话改稿（2026-11-11，待双方审核）沿用 `POST /api/v1/sessions`，补齐昵称、201 响应、UTC 到期时间、400/415/503 错误及 JSON 样例，提出 token、有效期、容量与进程内身份边界。没有新增续签/恢复接口，也不代表其余 v1 草案获确认；待审决定见本节清单。
- `v1` C05a 补充改稿（2026-11-11，PR #9 保持 Draft）记录用户转述的后端单方认可范围，新增 1 KiB 实际请求体字节限制、413 / `REQUEST_TOO_LARGE`、精确边界样例及 [B02.1 测试矩阵](#b021-开发验收测试矩阵)。明确 token 到期与已认证进行中对局的边界，主动续签及断线恢复凭据留给 B02.2/B09 单独设计与双方审核；10,000 会话仅为初始配置，尚无压测结论。完整改稿仍待 Android 审核和双方最终确认。

- `v1` C05a 协作决策补记（2026-11-11）：后端授权在待审契约上先行实现 B02.1，独立 Draft PR 暂以 `feature/server-session-contract` 为 base；Android 审核和跨端联调仍未完成，不自动合并或冻结公共协议。

- `v1` C05a 昵称简化（2026-11-11，后端决定，仍待 Android 审核）：长度仍为 1–20 码点，字符收窄为 Han 文字及 ASCII 字母/数字/下划线，拒绝内部空白、Emoji 和其他符号；首尾空白集合不变。同步请求/错误样例及 N01–N05 验收要求，不改变会话、Token、容量与时间语义；PR #9 / #10 保持 Draft stacked 关系。
