# 移动应用私有请求签名的纯算法重建与实证验证

## ——以红果短剧 7.4.9.32 的 V5 签名协议与登录态扩展为例

**摘要**　移动应用普遍在 HTTP 之上叠加私有请求签名（又称「设备指纹头」「安全头」）以区分真实客户端与脚本流量。
本文以 Android 红果短剧 7.4.9.32（`com.phoenix.read`，aid=8662）为研究对象，完成三项工作。
第一，提出并实践了一套**观测—假设—差分对拍**的签名重建方法：以自有真机上的动态插桩（Frida hook `NetworkParams.tryAddSecurityFactor`）为 oracle，
对请求头逐字节差分，识别出各头的结构、输入依赖与时间耦合关系；同时用**过拟合反驳**的方法修正了一个早期错误公式
（`X-Argus` 由 `[K&0xff,(K>>8)&0xff,0x30,0x6b]` 修正为 `base64(le32(X-Khronos))`）。
第二，将重建结果实现为**运行期零原生依赖**的纯 Java 签名器（`pure-algorithm-v04.10.03`），
产出 `X-Khronos / X-Helios / X-Medusa / X-Argus / X-Ladon / X-Gorgon`，并用 `_rticket` 可控抖动搜索命中 `hashF13` 的 branch-12 约束。
第三，把方法扩展到**协议层业务闭环**：设备画像与设备池、按路径白名单附加的登录态、以及**纯服务端**的 passport 短信登录
（新发现 `check_register=0` 分支与「设备公共参数须进 POST body」这一 403 根因）。
在真实网关上，搜索、榜单、推荐、剧集列表、播放直链、登录后个人中心等全部接口返回 `code=0`；
`mvn test` 24/24 通过；并发压测 42/42 通过（约 4.7 rps，签名失败数 0）。
本文同时报告了一组被证伪的阴性结论（112 字节会话态缺口、SDI token 等），以说明该领域「看似合理但被证伪」的假设如何被实验排除。

**关键词**　请求签名；设备指纹；协议逆向；Frida；差分对拍；哈希分支；短信登录；可复现性

**Abstract**　Mobile apps commonly layer proprietary request-signing headers (device-fingerprint / "security" headers) on top of HTTP.
We study Android Hongguo Short Drama 7.4.9.32 (`com.phoenix.read`, aid=8662).
First, we present an observation–hypothesis–differential-oracle methodology: using a Frida hook on
`NetworkParams.tryAddSecurityFactor` on our own device as an oracle, we decompose each signing header byte-by-byte,
and we show how an early (over-fitted) `X-Argus` formula was refuted and corrected to `base64(le32(X-Khronos))`.
Second, we implement the reconstructed scheme as a pure-Java signer with **no native dependency at runtime**
(`pure-algorithm-v04.10.03`), producing `X-Khronos / X-Helios / X-Medusa / X-Argus / X-Ladon / X-Gorgon`,
and we hit the branch-12 constraint of `hashF13` by controlled `_rticket` jitter.
Third, we extend the work to the protocol level: device-profile pool, path-allowlisted login state, and
**server-side** passport SMS login (we identify the 403 root cause and the `check_register=0` branch).
On the live gateway, all endpoints return `code=0`; `mvn test` passes 24/24; the concurrent soak test passes 42/42.
A set of refuted hypotheses (e.g. a 112-byte session-state gap) is reported for reproducibility.

**Keywords**　request signing; device fingerprint; protocol reverse engineering; Frida; differential oracle; hash branch; SMS login; reproducibility

---

## 1 引言

### 1.1 背景

移动应用在 TLS 之上又叠加了一层「业务安全」：请求头中携带 `X-Khronos`、`X-Helios`、`X-Medusa`、`X-Argus`、`X-Ladon`、`X-Gorgon`
等由客户端 SDK 现场计算的字段。服务端网关会校验其中一部分：不合法时可能返回 HTTP 200 但响应体为空（静默拦截），
这给协议分析带来了「没有错误码」的观测困难。

对这类协议的研究有两类典型路径：

1. **模拟执行路线**（如 unidbg / Unicorn2）：在模拟的 ARM 环境中加载官方 `.so`，构造设备态后调用其 JNI 入口，得到与真机一致的签名头。
   优点是「原样复现」，缺点是**运行期依赖原生二进制与模拟器**、状态脆弱（内存段累积、句柄未初始化即崩溃）、难以迁移。
2. **纯算法路线**：用语言无关的算法复刻签名函数（哈希、AES、自定义变换与字段编码），运行期无原生依赖。
   优点是**快、稳、可移植、可审计**；难点在于必须精确还原每一个字段与常量，并对「哪些字段是真门禁」给出实验证据。

本文选择第 2 条路线，并把它推进为一个可运行、可验证、可复现的端到端系统。

### 1.2 研究问题

- **RQ1**：如何从真机观测出发，**系统性地**把私有请求签名分解为可计算的结构并验证其正确性？
- **RQ2**：当观测样本有限时，如何识别并纠正**过拟合**的公式假设？
- **RQ3**：纯算法实现能否在真实网关下达到与「原样复现」方案相同的端到端通过率（不伪造、不降级）？
- **RQ4**：登录态与登录专属接口如何与签名协议协同，并保持「游客态—登录态」的可验证隔离？

### 1.3 主要贡献

1. **方法**：给出「真机 oracle（动态插桩）+ 逐字节差分 + 假设反驳」的签名重建流程，并以 `X-Argus` 公式修正作为过拟合识别案例。
2. **实现**：纯 Java 的 V5 签名器（`PureMetasecV5Signer` / `MedusaV5FullEnvelope` / `MetasecClassicHeaders`），
   覆盖 `X-Khronos`、`X-Helios`、`X-Medusa`、`X-Argus`、`X-Ladon`、`X-Gorgon`，并显式声明**不输出**、而非伪造 `X-Neptune` / `X-Soter`。
3. **协议层闭环**：设备画像与设备池；登录态**按路径白名单**附加；**纯服务端** passport 短信登录
   （定位 403 根因：URL/body 参数布局 + `check_register` 语义；并更正 `passport-sdk-version` 的传递方式）。
4. **可复现的评估**：真实网关的全接口 `code=0`、24 项测试、42/42 并发压测，以及一份**阴性结果台账**。

### 1.4 伦理与范围声明

本研究仅使用**作者自有设备、自有账号**的画像与凭据；不实现也不研究绕过官方验证码、风控或付费内容；
所有真机抓包数据不入库（`.gitignore`），日志脱敏；服务仅绑定本机；不对外提供访问。
本文不包含任何第三方闭源二进制。

---

## 2 相关工作

### 2.1 移动应用的设备指纹与请求签名

主流做法是客户端在 SDK 层收集设备与进程态（设备号、启动时间、随机 nonce 等），通过哈希、对称加密与自定义编码
生成一组随时间变化的请求头；服务端检查时间窗口、query 摘要与设备绑定关系。常见设计包括：

- **时间戳绑定**：头部或明文内包含 `ts` 及 `2×ts` 之类的自洽字段；
- **query 摘要**：明文内嵌 `SM3(query)` 的前若干字节，防止参数篡改；
- **分支（branch）约束**：哈希结果或 count 值决定现场走哪条发送路径，服务端可能只接受部分取值。

### 2.2 协议逆向的常见手段

- **静态分析**：反编译 DEX / 反汇编 `.so`，恢复调用链与常量；
- **动态插桩**：Frida/Xposed hook Java 或 Native 方法，直接观察运行时输入输出；
- **模拟执行**：unidbg + Unicorn 等加载 `.so` 并自举设备态；
- **公开参考实现**：社区整理的同版本算法（本文在算法层参考了 `research/medusa-v5-ref` 的 GPL-3.0 实现并移植到 Java）。

### 2.3 本文定位

与「加载 `.so` 的原样复现」不同，本文关注**可审计的纯算法实现**；与只给出「能通」的脚本不同，
本文强调**差分对拍测试、过拟合纠正与阴性结论**，并给出可复现的 PASS 判据。

---

## 3 研究对象与观测方法

### 3.1 目标协议概貌

| 项 | 值 |
|---|---|
| 应用 | 红果短剧 `com.phoenix.read` 7.4.9.32（`version_code=74932`，`aid=8662`） |
| 业务网关 | `api5-normal-sinfonlinea.fqnovel.com` |
| 登录网关（passport） | `security.snssdk.com` |
| 典型请求 | `/reading/bookapi/bookmall/tab/v`（推荐）、`/reading/bookapi/search/suggest/v`（搜索）、`/novel/player/multi_video_detail/v1/`（剧集）、`/novel/player/multi_video_model/player/v1`（播放直链） |
| 常规请求头 | `user-agent`、`accept`、`x-tt-store-region`、`x-tt-store-region-src`、`x-vc-bdturing-sdk-version`、`lc`、`x-xs-from-web` 等（约 10 个） |
| 安全头 | `X-Khronos`、`X-Helios`、`X-Medusa`、`X-Argus`、`X-Ladon`、`X-Gorgon`（6 个） |

### 3.2 测量手段：真机 + Frida

观测环境为一台 Android 13（API 33，`arm64-v8a + armeabi-v7a`）测试机，安装 7.4.9.32 后以 Frida 动态插桩：

- hook 点：`com.bytedance.frameworks.baselib.network.http.NetworkParams.tryAddSecurityFactor(String, Map)`
  —— 该方法的入参是 URL 与请求头表，返回值是追加了安全头的头表，因而是**最靠近发送现场的 oracle**；
- Frida 17 移除了内置 Java bridge，脚本需 `import Java from 'frida-java-bridge'` 并预编译为 bundle；
- 观测到的一次抓包：URL 长 3618 字符，含 10 个常规请求头与 6 个安全头（`X-Khronos=1798439850` 等）。

> 工程注记：Frida server 17.16.4 与 client 17.27.0 在 32 位进程 spawn 时在 `frida-agent-32.so +0x51199e` 崩溃（fault addr 0x24），
> 降至 17.5.2（server/client 同版本）后稳定。

### 3.3 数据与合规

抓包夹具（`logs/real_device_medusa.json`）含真实设备标识，**不入库**，缺失时对拍测试自动跳过（JUnit `Assume`）。
本文所有数值均为脱敏后的统计量。

---

## 4 方法：从观测到纯算法

### 4.1 差分对拍（differential oracle）

基本流程：

1. **采样**：同一设备上重复触发目标接口，得到 (URL, headers, 安全头) 对；
2. **分解**：对每个安全头，先做「是否持续存在 / 长度是否恒定 / 是否随 ts 线性」的统计；
3. **假设**：给出候选公式；
4. **对拍**：用候选公式离线复算，与真机字节比对；
5. **反驳**：若不一致，排除该假设并记录（阴性结论台账）。

### 4.2 六头的结构

| 头 | 观测（7.4.9.32 真机） | 结构 |
|---|---|---|
| `X-Khronos` | 十位秒级时间戳 | 直接取 `ts` |
| `X-Helios` | 36 字节（48 字符） | `helios(ts, random)` 纯函数；随机数可从明文解出后逐字节复算 |
| `X-Medusa` | 生 945 字节 raw（base64 1260 字符） | v04.10.03 设备信封（见 §4.3） |
| `X-Argus` | 4 字节（base64 8 字符） | `base64(le32(X-Khronos))` |
| `X-Ladon` | 4 字节（8 字符） | 真机每请求随机，非 `be32(ts)`；网关不校验 |
| `X-Gorgon` | 52 位十六进制 | MD5 + S-box 变换；真机前缀 `0404…`，网关不校验 |

`X-Neptune` 与 `X-Soter` 在 7.4.9.32 的真机请求中**不发送**（旧版 6.8.1.32 才出现 12/120 字符诊断头）。本文选择**不输出**而不是伪造。

### 4.3 X-Medusa 明文与关键原语

以离线解密工具（`tools/decrypt_medusa_v5.py`）解出 `X-Medusa` 明文后，可以观察到字段级结构，例如：

- `f5 = device_id`：与 URL 中的 `device_id` 同源（**服务端强校验**）；
- `f12 = f17 = 2 × X-Khronos`：时间戳自洽字段；
- `f14 = SM3(query)[:6]`：query 摘要（真机两次样本 `88db3f08104f` / `c1ae08e45805` 均一致）；
- `f21`：协议版本相关字段（真机样本 624，服务端构造 369）；
- `f16`：设备令牌（deviceToken）。

需要的原语包括：`SM3`、`AES`、`hashF13`（含 branch 分支）、`xmxor`、自定义 protobuf 风格编码与 `Helios`。

### 4.4 过拟合的识别：X-Argus 案例

早期基于 MuMu 模拟器样本得到的假设是：

```
X-Argus = base64( [K & 0xff, (K >> 8) & 0xff, 0x30, 0x6b] )      （K = X-Khronos）
```

该式在若干 MuMu 样本上「恰好」成立，因为那些样本时间戳的第三字节恰好是 `0x30`。
真机抓包（`X-Khronos=1798439850`）得到 `X-Argus=qgMyaw==`（解码 `aa 03 32 6b`，正好是 `le32(ts)`），由此修正为：

```
X-Argus = base64( le32(X-Khronos) )
```

这提示一个可复用的判别规则：**样本数有限时，优先怀疑「常量位置上的伪常量」**；
用真机（不同设备、不同时间）样本做外部验证，是对抗过拟合的必要步骤。

### 4.5 branch-12 与可控抖动搜索

`hashF13` 在真机上的 branch 取值并不固定：MuMu 40 条样本覆盖 0..15，真机样本为 3。
服务端实现固定为 branch 12 分支；为了与一阶自洽字段共存，签名器在生成 `_rticket` 时做**可控抖动**（最多 1024 次尝试），
直到 `hashF13` 落在 branch 12，并同步写回 `x-ss-req-ticket` / `x-ss-stub`。
因此对非 12 分支的真机样本，本文只校验 `SM3(query)` 等不变量，而**不做** `f13` 的逐字节对拍（这是有意的显式取舍）。

---

## 5 系统实现

### 5.1 架构

```text
浏览器（静态网页端：首页/榜单/搜索/详情/播放/登录/我的）
   │  HTTP/1.1  :9091
   ▼
Spring Boot ── controller/  HongguoController · DeviceController · VideoController
           ├─ service/    HongguoApiClient（统一发包）· Search / Rank / Recommend / Playlist
           │              LoginService（passport 登录）· UserService（登录后专属）
           │              SessionService · CacheService · RateLimiter · DramaParser
           ├─ sign/       PureMetasecV5Signer · MedusaV5FullEnvelope · MetasecClassicHeaders
           └─ config/     DeviceProfileService（画像）· DeviceProfileRegistry（设备池）
   ▼
上游网关（api5-normal-sinfonlinea.fqnovel.com / security.snssdk.com）
```

### 5.2 签名器（纯算法，无原生依赖）

`PureMetasecV5Signer.sign(url, payload)` 的步骤：

1. 取设备画像（`baseQuery` 等），构造 `MedusaV5FullEnvelope`（`v04.10.03`、`field21=369`）；
2. 以当前时间戳 `ts` 生成 `X-Khronos`、`X-Helios`；
3. 计算 `X-Medusa`（`SM3` + `hashF13` + 编码）；
4. 计算经典三头 `X-Argus` / `X-Ladon` / `X-Gorgon`（可用 `hongguo.sign.classic-headers` 开关）；
5. 抖动 `_rticket` 并回写 URL（保持 query 摘要与签名自洽），返回 `signed headers`；
6. `selfTest()` 提供纯计算自检（不访问网络）。

设备画像轮换时，信封按 `identityKey` 自动重建，保证 `f5 == device_id` 与 URL 同源。

### 5.3 设备画像与设备池

- `DeviceProfileService`：加载 `config/session.json`（原始 query 串 `baseQueryRaw` + 解析后的 `baseQuery` + `sessionHeaders`），
  对外提供脱敏摘要与 BYO（bring-your-own）原子更新；
- `DeviceProfileRegistry`：设备池（`config/devices.json`），支持自注册、按使用次数（200）与失败次数（3）轮换、`verified` 标记；
  自生成设备可通过搜索/榜单/推荐/剧集列表，但 `video_model` 直链要求服务端已注册设备身份，新设备默认 `verified=false`。

### 5.4 登录态分层：按路径白名单附加

登录态（`cookie` + `x-tt-token`）**只**附加到白名单路径前缀：

```
/reading/bookapi/search/      /reading/bookapi/bookmall/     /reading/bookapi/read_history/
/reading/bookapi/bookshelf/   /reading/user/                 /reading/ugc/person/
/novel/commentapi/user/
```

播放接口（`/novel/player/*`）**保持游客态**。该白名单由单元测试断言（`LoginServiceTest`）。
登录态落盘 `config/login.json`（不入库），带 `expiresAt`，过期自动失效。

**登录生效判据**：登录后调用 `/reading/user/info/v`，其 `req_id` 必须等于登录 `uid`（`uidMatches=true`）——
这可以防止游客态返回的假数据冒充「登录成功」。

### 5.5 纯服务端短信登录（passport）

真机 logcat 显示短信登录走**独立域名** `security.snssdk.com`；反编译 account SDK（`classes26.dex`）与单变量探测给出协议细节：

- URL：`/passport/mobile/send_code/v1/?passport-sdk-version=5051455`（**不是**把设备 query 拼在 URL 上）；
- POST body = 业务表单 + SDK 公共字段 + 设备公共参数：

  | 字段 | 值 / 编码 |
  |---|---|
  | `mobile`、`type`、`unbind_exist` | UTF-8 字节逐字节 XOR 5 后的小写十六进制（`StringUtils.encryptWithXor`） |
  | `mix_mode` | `1` |
  | `check_register` | `0`（`1` 会走「换绑手机号」分支，返回 1001） |
  | `auto_read` | `0` |
  | `account_sdk_source` | `app` |
  | `passport_support_flow` | 空 |
  | 设备公共参数 | `profile.getBaseQuery()` 中的 34 项（`aid`、`device_id`、`iid`、`cdid`、`version_code`…，去 `_rticket`） |

- 响应为 gzip，需按 `Content-Encoding` 解压后解析；
- 参数语义（实测探测）：`type=1` + `check_register=0` 才是「验证码登录」；`check_register=1` → 1001；
  `type=0` → 1204；`type=2/4/5/6` → 3052；错码校验 → 1203。

**403 根因**：早期实现把整条设备 query 拼在 URL 上、body 只放手机号，被 passport 网关以 `HTTP 403` 空响应拒绝；
把公共参数移入 POST body、URL 只保留 `passport-sdk-version` 后，`POST /api/login/sms/send` 返回 `code=0, mobileTicketReady=true`。

### 5.6 网页端与视频流代理

- 前端为原生 HTML/CSS/JS（无第三方依赖）：`#/home`、`#/rank`、`#/search`、`#/drama/<id>`、`#/login`、`#/me`；
- 播放：`GET /api/playlist/tracks` 取得 `mainUrl` 后，通过同源代理 `GET /api/video/stream?url=...` 流式回放，
  代理只允许白名单域名 `*.qznovelvod.com`，并透传 `Range` 请求（返回 206 与 `Content-Range`），保证进度条可拖动；
- 登录：网页端 `/api/login/sms/send` → `/api/login/sms/verify`，登录后「我的」页面展示个人资料、金币、收藏、追更与历史。

---

## 6 实验与结果

### 6.1 实验环境

| 项 | 配置 |
|---|---|
| 服务端 | JDK 11，Spring Boot 2.6.3，`127.0.0.1:9091` |
| 签名后端 | `pure-algorithm-v04.10.03`（纯 Java，无原生依赖） |
| 观测真机 | Android 13（API 33），`armeabi-v7a` 主 ABI，Magisk root，adb over Wi-Fi |
| 测试工具 | JUnit 5（`mvn -B -o test`）、`tools/soak_test.py`、`tools/decrypt_medusa_v5.py`、`tools/verify_helios.py` |

### 6.2 签名一致性（真机对拍）

| 校验项 | 结果 |
|---|---|
| `X-Helios` 逐字节复算（`verify_helios.py`，从明文取随机数） | 一致（36B / 48 字符） |
| `X-Medusa` 明文 `f14 = SM3(query)[:6]`（两次真机样本） | 一致（`88db3f08104f`、`c1ae08e45805`） |
| `X-Medusa` 明文 `f12 = f17 = 2×X-Khronos`、`f5 = device_id` | 一致 |
| `X-Argus = base64(le32(X-Khronos))` | 一致（修正后的公式） |
| `X-Medusa` 长度（真机画像） | 719 字节 raw（真机样本 945 字节，差异来自设备字段长度与 `f21`） |
| `X-Gorgon` 前缀 | 真机 `0404…`，与公开参考 `8404…` 不同（网关不校验，保持不伪造） |

### 6.3 真实网关全接口验收

| 接口 | 数据源（`source`） | 实测 |
|---|---|---|
| `GET /api/search` | `pure-v5:/reading/bookapi/search/suggest/v` | `code=0`，返回真实条目与相关搜索词 |
| `GET /api/rank` | `unsigned:/reading/bookapi/bookmall/cell/change/v` | `code=0` |
| `GET /api/recommend` | `unsigned:/reading/bookapi/bookmall/tab/v` | `code=0`，支持排序 / 题材筛选 |
| `GET /api/playlist` | `pure-v5:/novel/player/multi_video_detail/v1/` | `code=0`，完整 `episodes`（如 156 集） |
| `GET /api/playlist/tracks` | `pure-v5:/novel/player/multi_video_model/player/v1` | `available=true`，真实 `mainUrl`，代理返回 `206 video/mp4` |
| `GET /api/me` | `login:/reading/user/info/v` | `code=0`，`uidMatches=true` |
| `GET /api/bookshelf` | `login:/reading/bookapi/bookshelf/video/list/v` | `code=0`，`count=1`（真机点收藏后出现） |
| `GET /api/subscribe` | `login:/reading/user/subscribe/list/v0/` | `code=0`（该账号 0 条） |
| `GET /api/history` | `login:/reading/bookapi/read_history/list/v` | `code=0` |
| `GET /api/wallet` | `login:/reading/user/wallet/account/info/v` | `code=0` |
| `POST /api/login/sms/send` | `security.snssdk.com/passport/mobile/send_code/v1/` | `ok=true, code=0, mobileTicketReady=true` |
| `POST /api/login/sms/verify`（错码） | `/passport/mobile/sms_login/` | `code=1203`（契约通过，不再 403） |

### 6.4 自动化测试与并发稳定性

| 测试 | 结果 |
|---|---|
| `mvn -B -o test`（单元 + 网关冒烟 + 登录态 + 真机 oracle） | **24/24 PASS** |
| `GatewaySmokeTest`（搜索建议 / 搜索服务 / 榜单 / 推荐 / 剧集列表） | 5/5 PASS |
| `LoginGatewayTest`（登录后个人中心 `uidMatches`、书架/追更/历史/钱包） | 2/2 PASS（无登录凭据时 `Assumptions` 跳过） |
| `tools/soak_test.py --rounds 6 --workers 6` | **42/42 PASS**（8.9–11.2 s，约 3.8–4.7 rps） |
| 更长压测（历史记录） | `--rounds 10 --workers 8` → 70/70 PASS；`--duration 75 --workers 6` → 388/388 PASS（4.92 rps，`signCount` 64→204） |
| `/api/health` | `signatureValid=true`、`medusaRawBytes=719`、`consecutiveFailures=0` |

### 6.5 与「加载 `.so` 模拟执行」的对比（定性）

| 维度 | unidbg/Unicorn2 路线（本项目早期） | 纯算法路线（当前） |
|---|---|---|
| 运行期依赖 | 原生 `.so` + 模拟器 | 无（纯 JVM） |
| 资源占用 | 内存段/句柄状态大，需修补（曾因内存 section 累积在 18 次签名后触发 native 断言） | 轻量，纯计算 |
| 稳定性 | 轮换与并发下脆弱 | 压测 `consecutiveFailures=0` |
| 可移植性 | 绑定 ABI（armeabi-v7a） | 任意 JVM 平台 |
| 可审计性 | 黑盒调用 | 逐字段可读、可对拍 |

### 6.6 阴性结果（被证伪的假设）

| 假设 | 证伪方式 |
|---|---|
| 「X-Medusa 缺 112 字节 = TEE / 设备会话态」 | 逐字节解密明文 + 单变量 A/B：门禁是 `f5 == device_id` 与 `f15.f2` 哨兵，与 112B 无关 |
| 「104 字节缺口 = SDI token 的 base64 文本」 | 明文解密推翻 |
| 「X-Argus = `[K&0xff,(K>>8)&0xff,0x30,0x6b]`」 | 真机样本推翻 → 修正为 `le32(X-Khronos)` |
| 「X-Helios 与设备态有关，是门禁」 | 复算证明是 `ts + random` 纯函数 |
| 「X-Gorgon / X-Ladon 是硬门禁」 | 真实网关 A/B：禁用后仍 `code=0` |
| 「passport 403 是签名不对」 | 反编译 SDK 后发现是 URL/body 参数布局 + `check_register` 语义问题 |

---

## 7 讨论

### 7.1 有效性威胁

- **版本依赖**：所有常量、字段与 branch 规则均针对 7.4.9.32；上游版本更新可能导致失效（本文的 `source` 字段显式标注数据来源，便于发现降级）。
- **样本偏差**：真机样本来自单台设备；`hashF13` branch 的分布（0..15）来自 MuMu 样本统计，样本量有限。
- **网关策略变化**：目前不校验 `X-Gorgon` / `X-Ladon`，但未来可能收紧（届时需要重新对拍）。
- **账户因素**：登录后接口的通过性与账号状态相关（本文只验证了自有账号）。

### 7.2 对协议设计的启示（防御方视角）

1. 把「真正校验的字段」与「陪衬字段」区分开很难被外部观察到——**静默 200 空响应**对研究者友好度低，也容易让分析者走大量弯路；
2. 单一时间戳派生字段（如 `X-Argus`）对客户端是「零成本」，但一旦被外部用外部样本反驳，就会暴露结构；
3. 分支型哈希（branch）本质上是**软约束**：若服务端只接受部分分支，请示出明确错误码，或让分支覆盖全部取值。

### 7.3 伦理与合规

本文的观测只发生在自有设备与自有账号上，数据不入库，服务仅监听本机，不提供绕过风控的能力。
研究结果的作用是**理解与评估**此类轻量级客户端签名的安全性，而非支持对第三方服务的滥用。

---

## 8 结论与展望

本文围绕红果短剧 7.4.9.32 的私有请求签名，给出了一条从真机观测到纯算法实现、再到协议层登录闭环的完整路径。
主要经验是：

1. **oracle 优先**：把「最靠近发送现场的 hook 点」当作真值来源，避免从反编译结果反向猜测；
2. **过拟合识别**：对有限样本的「常量位置」保持怀疑，用外部样本反驳；
3. **诚实降级**：不输出无法生成的头部、缺失数据显式标 `null` / `available=false`，便于评测与审计；
4. **协议层闭环**：登录态用「路径白名单 + 判据 `uidMatches`」的隔离方式，可测、可验、可回滚。

未来工作：更多真机样本的 branch 分布统计、`hashF13` 的完整分支实现、登录态过期自动刷新（`refreshToken`）、
以及把对拍与版本漂移检测固化为定时任务（签名一旦与真机不一致即告警）。

---

## 参考文献

1. National Cryptography Administration of China. *GB/T 32905-2016: SM3 Cryptographic Hash Algorithm*（2016）.
2. NIST. *FIPS 197: Advanced Encryption Standard (AES)*（2001）.
3. Frida 项目. *Frida: Dynamic Instrumentation Toolkit*（文档与 API 参考，2026）.
4. unidbg 项目. *unidbg: emulate Android native libraries*（GitHub 开源，2026）.
5. drpys 等. *移动端 V5 播放签名参考实现*（Kotlin，GPL-3.0-only，见 `research/medusa-v5-ref/`）.
6. IETF. *RFC 7233: Hypertext Transfer Protocol (HTTP/1.1): Range Requests*（2014）.
7. Spring Boot 官方文档（2.6.x 参考手册，2021）.
8. 本项目内部文档：`docs/ARCHITECTURE.md`、`docs/algorithms/SEVEN_HEADERS_SPEC.md`、`docs/research/PASS_CRITERIA.md`（2026）.

---

## 附录 A 复现步骤

```bash
# 1. 启动服务（需要 config/session.json 设备画像，见 README）
mvn -B -o test
mvn -B -o spring-boot:run

# 2. 健康检查
curl -s http://127.0.0.1:9091/api/health

# 3. 内容接口
curl -s "http://127.0.0.1:9091/api/search?q=双面&limit=3"
curl -s "http://127.0.0.1:9091/api/recommend?limit=6"
curl -s "http://127.0.0.1:9091/api/playlist?seriesId=7718122896798796825&limit=3"

# 4. 短信登录（自有手机号）
curl -s -X POST http://127.0.0.1:9091/api/login/sms/send -H 'Content-Type: application/json' -d '{"mobile":"1XXXXXXXXXX"}'

# 5. 并发压测
python tools/soak_test.py --rounds 6 --workers 6

# 6. 网页端
#    打开 http://127.0.0.1:9091/ → 推荐 / 榜单 / 搜索 / 详情播放 / 登录 / 我的
```

## 附录 B 术语表

| 术语 | 含义 |
|---|---|
| 七神头 / 安全头 | 请求中由客户端 SDK 计算的一组签名头（`X-Khronos` 等） |
| 设备画像 | URL query 与请求头中的设备参数集合（`baseQuery` / `sessionHeaders`） |
| 设备池 | 多组设备画像的集合，用于轮换与失败切换 |
| 对拍 / oracle | 以真机抓包为真值逐字节比较本地计算 |
| branch | `hashF13` 的分支取值（0..15），决定查询表与输出路径 |
| `_rticket` | 每次请求变化的票据参数，签名器用它做可控抖动 |
| 登录态白名单 | 仅对指定路径前缀附加 `cookie` / `x-tt-token` |
| `uidMatches` | 登录生效判据：`/reading/user/info/v` 的 `req_id` 等于登录 `uid` |

---

*声明：本文为学术研究与安全学习用途；所有实验均在作者自有设备与账号上完成，不包含任何绕过官方风控或商业用途的能力。*
