# 红果短剧 · 纯服务端模拟研究与演示（hongguo-short-drama）

![Java](https://img.shields.io/badge/Java-11-orange)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-2.6.3-brightgreen)
![License](https://img.shields.io/badge/License-GPL--3.0-blue)
![Signer](https://img.shields.io/badge/signer-pure--algorithm--v04.10.03-purple)

用**纯 Java 算法**复现 Android 红果短剧（`com.phoenix.read` 7.4.9.32）的私有请求签名
（`X-Khronos` / `X-Helios` / `X-Medusa` / `X-Argus` / `X-Ladon` / `X-Gorgon` 等），
并以 Spring Boot + 内置网页端提供**推荐、榜单、搜索、剧集详情、在线播放、短信登录、个人中心**的一站式研究演示。

- 运行期**零** unidbg / Unicorn2 / Frida / 真机 / 模拟器依赖；签名全部由 `sign/` 包内的纯算法实现现场计算。
- 不伪造任何签名头与数据：网关不校验的回答“不输出”（`X-Neptune` / `X-Soter`），上游不可用时显式降级（`available=false`）。
- 网页端开箱即用：浏览器访问 `http://127.0.0.1:9091/` 即可浏览与在线观看，支持短信验证码登录后查看个人中心 / 收藏 / 追更 / 历史 / 钱包。

> ⚠️ **声明**：本项目仅用于**学术研究、协议分析与安全学习**，所有请求均使用使用者**自有设备、自有账号**的画像与凭据。
> 不提供任何绕过官方风控 / 验证码 / 付费内容的能力，不用于商业目的。详见 [`SECURITY.md`](SECURITY.md)。

---

## 目录

- [功能特性](#功能特性)
- [界面截图](#界面截图)
- [快速开始](#快速开始)
- [配置说明](#配置说明)
- [HTTP 接口](#http-接口)
- [目录结构](#目录结构)
- [签名实现](#签名实现)
- [登录态设计](#登录态设计)
- [测试与验收](#测试与验收)
- [文档索引](#文档索引)
- [已知边界](#已知边界)
- [参与贡献](#参与贡献)
- [许可与致谢](#许可与致谢)

---

## 功能特性

| 能力 | 说明 | 数据来源 |
|---|---|---|
| 推荐流 | 按排序 / 题材过滤，翻页加载 | `GET /reading/bookapi/bookmall/tab/v` |
| 榜单 | 红果书城榜单列表 | `GET /reading/bookapi/bookmall/cell/change/v` |
| 搜索 | 关键词搜索 + 相关搜索词 | `GET /reading/bookapi/search/suggest/v`（纯算法 V5 签名） |
| 剧集详情 | 标题、封面、简介、全部剧集列表 | `POST /novel/player/multi_video_detail/v1/`（V5 签名） |
| 在线播放 | 获取真实播放直链并经同源代理流式播放（支持 Range 拖动） | `POST /novel/player/multi_video_model/player/v1` + `GET /api/video/stream` |
| 短信登录 | 纯服务端调用 passport 下发短信验证码并提交验证 | `security.snssdk.com/passport/mobile/send_code/v1/` → `/sms_login/` |
| 登录后专属 | 个人中心、我的收藏（书架）、我的追更、浏览历史、钱包 | `/reading/user/*`、`/reading/bookapi/bookshelf/*`、`/reading/bookapi/read_history/*` |
| 设备池 | 设备画像自注册与轮换（种子设备优先，失败/超次自动轮换） | `config/devices.json` |
| 观测 | 健康检查、签名自检、登录态、压测脚本 | `/api/health`、`tools/soak_test.py` |

网页端为原生 HTML/CSS/JS（无第三方依赖、无构建步骤），路由：`#/home`、`#/rank`、`#/search`、`#/drama/<seriesId>`、`#/login`、`#/me`。

## 界面截图

| 推荐首页 | 剧集详情 / 在线播放 |
|---|---|
| ![home](docs/assets/screenshots/home.jpg) | ![drama](docs/assets/screenshots/drama.jpg) |

| 搜索 | 我的（登录后） |
|---|---|
| ![search](docs/assets/screenshots/search.jpg) | ![me](docs/assets/screenshots/me.jpg) |

---

## 快速开始

### 环境要求

- JDK 11+、Maven 3.6+
- Python 3（可选，仅用于 `tools/soak_test.py` 压测与离线分析脚本）
- 一个红果短剧 7.4.9.32 真实设备画像（`config/session.json`）—— 来自**你自有设备**的抓包（见下文）
- 一个你自己的红果账号（可选，体验登录后功能需要）

### 构建与启动

```bash
# 1. 本地已有依赖时（推荐，离线）
mvn -B -o test          # 单元测试 + 真实网关冒烟（需已配置设备画像）
mvn -B -o spring-boot:run

# 2. 或使用带端口预检与异常重启看护的启动脚本
bash tools/run_server_supervised.sh     # 日志写入 logs/server_supervised.log
```

服务默认监听 `http://127.0.0.1:9091`，浏览器打开即可使用网页端。

### 配置设备画像（`config/session.json`）

`config/session.json`、`config/login.json`、`config/devices.json` **不入库**（见 `.gitignore`）。
模板见 `config/session.example.json`，字段含义：

| 字段 | 说明 |
|---|---|
| `apiHost` | 业务网关域名（如 `api5-normal-sinfonlinea.fqnovel.com`） |
| `baseQuery` / `baseQueryRaw` | 红果请求的原始设备 query（`device_id`/`iid`/`cdid`/`klink_egdi`/分辨率/OS 等） |
| `sessionHeaders` | 真机请求头（`user-agent`、`accept`、`x-tt-store-region`、`passport-sdk-version` 等） |
| `userAgent` | 与 `sessionHeaders.user-agent` 一致 |

两种注入方式：

1. 手写 `config/session.json`（参照 `config/session.example.json`），或
2. 运行时 `POST /api/session/update` 提交 `deviceQuery` / `sessionHeaders` / `apiHost` / `baseQueryRaw`（原子落盘并清缓存）。

配置完成后访问 `GET /api/health` 应看到：

```json
{
  "ok": true,
  "signBackend": "pure-algorithm-v04.10.03",
  "signatureValid": true,
  "login": { "loggedIn": false },
  "profile": { "apiHost": "api5-normal-sinfonlinea.fqnovel.com", "versionCode": "74932" }
}
```

> 没有真实设备画像时，服务仍可启动，但上游会拒绝请求；`/api/health` 的 `signatureValid` 只代表本地签名器自检。

### 网页端使用

1. 打开 `http://127.0.0.1:9091/` → 推荐首页（可按排序/题材筛选，点卡片进入剧集详情）。
2. 剧集详情页 → 点「点击播放第 1 集」或任意集数 → 在线播放（自动连播下一集）。
3. 右上角「登录」→ 输入手机号 → 获取验证码（服务端直发短信）→ 输入验证码 → 登录。
4. 登录后进入「我的」：个人资料、金币、我的收藏、我的追更、浏览历史。

---

## 配置说明

`src/main/resources/application.properties`：

| 键 | 默认 | 说明 |
|---|---|---|
| `server.port` | `9091` | HTTP 端口（仅本机监听） |
| `hongguo.api-host` | `api5-normal-sinfonlinea.fqnovel.com` | 业务网关 |
| `hongguo.session-file` | `config/session.json` | 设备画像文件 |
| `hongguo.device.pool-file` | `config/devices.json` | 设备池文件 |
| `hongguo.device.max-use-per-device` | `200` | 单设备最大使用次数，超过后轮换 |
| `hongguo.device.max-failures-per-device` | `3` | 单设备最大失败次数，超过后轮换 |
| `hongguo.device.auto-register` | `true` | 允许自注册候选设备 |
| `hongguo.sign.classic-headers` | `true` | 输出经典三头 `X-Argus` / `X-Gorgon` / `X-Ladon` |
| `hongguo.gzip-body` | `true` | 请求 body gzip 压缩 |
| `hongguo.min-request-interval-ms` | `350` | 上游请求节流 |
| `hongguo.max-retries` | `3` | 失败重试次数 |

其他文件：

- `config/session.example.json` / `config/login.example.json`：模板（入库）
- `config/session.json` / `config/login.json` / `config/devices.json`：真实运行数据（**不入库**）

---

## HTTP 接口

统一响应包含 `ok`、`code`、`count`、`source`、`signed`，**不伪造缺失数据**（缺什么返回 `null` 或 `available=false`）。

### 内容接口

| 方法 | 路径 | 参数 | 说明 |
|---|---|---|---|
| GET | `/api/search` | `q`,`limit`(≤50) | 搜索短剧（`pure-v5:search/suggest/v`） |
| GET | `/api/rank` | `board`,`offset`,`limit`(≤50) | 榜单（`unsigned:bookmall/cell/change/v`） |
| GET | `/api/recommend` | `sort`,`theme`,`offset`,`limit` | 推荐流（`unsigned:bookmall/tab/v`） |
| GET | `/api/recommend/filters` | — | 推荐过滤维度 |
| GET | `/api/playlist` | `seriesId`,`limit`(≤200) | 剧集列表（`pure-v5:multi_video_detail/v1/`） |
| GET | `/api/playlist/tracks` | `vids`,`limit`(≤5) | 播放直链（`mainUrl` / `backupUrl` / `spadeA`） |
| GET | `/api/video/stream` | `url` | 同源视频流代理（仅白名单 `*.qznovelvod.com`，透传 Range/206） |

### 登录接口

| 方法 | 路径 | 参数 | 说明 |
|---|---|---|---|
| GET | `/api/login/status` | — | 登录态、有效期、附加路径清单 |
| POST | `/api/login/sms/send` | `mobile` | 服务端直发短信验证码（返回 `mobileTicketReady=true`） |
| POST | `/api/login/sms/verify` | `mobile`,`code` | 提交验证码完成登录，提取 cookie / `x-tt-token` / `uid` 并持久化 |
| POST | `/api/login` | `cookie`,`x-tt-token`,`uid`,`expiresAt` | BYO 导入真实登录凭据（自备） |
| POST | `/api/login/refresh` | — | 刷新登录态（无 refreshToken 返回 `needsReauth=true`） |
| POST | `/api/login/logout` | — | 清除登录态 |

### 登录后专属（游客调用返回 400）

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/me` | 个人中心（`uidMatches=true` 判据 + 昵称/红果号/头像） |
| GET | `/api/bookshelf` | 我的收藏（短剧书架） |
| GET | `/api/subscribe` | 我的追更 |
| GET | `/api/history` | 浏览历史 |
| GET | `/api/wallet` | 钱包 / 账户资产 |

### 会话与设备

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/health` | 健康检查（签名自检、登录态、脱敏画像） |
| GET | `/api/health/sign-test` | 纯算法 V5 签名自检 |
| GET | `/api/session/status` | 会话状态与签名计数 |
| POST | `/api/session/update` | BYO 注入设备画像 / 会话请求头 |
| GET | `/api/device/status` | 设备池清单与当前激活设备 |
| POST | `/api/device/register` | 自注册 N 个候选设备画像 |
| POST | `/api/device/rotate` | 轮换设备 |
| POST | `/api/device/select` | 选择指定设备（`id`） |
| POST | `/api/device/verify` | 标记设备是否已验证（`id`,`verified`） |
| DELETE | `/api/device/{id}` | 移除设备 |

完整参数与响应结构见 [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md)。

---

## 目录结构

```text
hongguo-short-drama/
├─ src/main/java/com/hongguo/drama/
│  ├─ HongguoDramaApplication.java    Spring Boot 入口
│  ├─ controller/                     REST 入口（HongguoController / DeviceController / VideoController）
│  ├─ service/                        业务与发包（HongguoApiClient / Search / Rank / Recommend /
│  │                                  Playlist / Login / User / Session / Cache / RateLimiter / DramaParser）
│  ├─ sign/                           纯算法签名（PureMetasecV5Signer / MedusaV5FullEnvelope / MetasecClassicHeaders）
│  └─ config/                         设备画像与设备池（DeviceProfileService / DeviceProfileRegistry）
├─ src/main/resources/
│  ├─ application.properties
│  └─ static/                         网页端（index.html / css/app.css / js/app.js）
├─ src/test/java/...                  单元测试 + 真实网关冒烟 + 登录态验收 + 真机 oracle 对拍
├─ config/                            运行配置模板（真实画像/凭据不入库）
├─ docs/                              架构、算法规格、验收台账、学术论文、截图
├─ tools/                             压测、离线解密/对拍、启动看护脚本
├─ research/medusa-v5-ref/            参考实现（外部项目，仅作算法对照）
├─ LICENSE  README.md  CONTRIBUTING.md  SECURITY.md  CHANGELOG.md
└─ pom.xml
```

---

## 签名实现

七神头逐头规格、现场写出点与推导过程见 [`docs/algorithms/SEVEN_HEADERS_SPEC.md`](docs/algorithms/SEVEN_HEADERS_SPEC.md)。

| 头 | 7.4.9.32 状态 | 本项目实现 |
|---|---|---|
| `X-Khronos` | 必需 | 秒级时间戳 |
| `X-Helios` | 必需 | 36B：`ts + random` 纯函数（`helios()`） |
| `X-Medusa` | 必需 | V5 完整设备信封（`v04.10.03`、`field21=369`、SM3 / hashF13 / xmxor / AesV3V5），`f5=device_id`、`f14=sm3(query)[:6]` |
| `X-Argus` | 兼容 | `base64(le32(X-Khronos))`（4B） |
| `X-Ladon` | 兼容（网关不校验） | `be32(ts)` 填充 |
| `X-Gorgon` | 兼容（网关不校验） | MD5 + S-box 变换（52 hex） |
| `X-Neptune` / `X-Soter` | 7.4.9.32 真机不发送 | **不输出**（`/api/health` 明确标注 `not-emitted-in-74932`） |

`X-Medusa` 的 `hashF13` 在真机上存在分支分布（0..15），本项目采用 branch-12 专用实现 + `_rticket` 抖动命中；
`X-Khronos` 时间戳由签名器现场生成并写回 URL 参数保证自洽。

## 登录态设计

- **只对白名单路径附加登录态**：`/reading/bookapi/search/`、`bookmall/`、`read_history/`、`bookshelf/`、
  `/reading/user/`、`/reading/ugc/person/`、`/novel/commentapi/user/`；**播放接口 `/novel/player/*` 保持游客态**。
- **登录凭据存放**：`config/login.json`（不入库，`.gitignore`）；过期自动失效。
- **短信登录**：`/api/login/sms/send` → `POST security.snssdk.com/passport/mobile/send_code/v1/?passport-sdk-version=5051455`，
  表单含 XOR(5) 十六进制编码的 `mobile/type/unbind_exist`、`mix_mode=1`、`check_register=0`、`auto_read=0`、
  `account_sdk_source=app` 以及 `profile.getBaseQuery()` 的设备公共参数（详见 `LoginService`）；
  `/api/login/sms/verify` → `/passport/mobile/sms_login/`。
- **登录生效判据**：登录后 `/reading/user/info/v` 的 `req_id` 必须等于登录 `uid`（`uidMatches=true`），
  避免游客假数据冒充登录态。

## 测试与验收

```bash
mvn -B -o test                                   # 单元 + 网关冒烟 + 登录态 + 真机 oracle（缺夹具自动跳过）
python tools/soak_test.py --rounds 6 --workers 6 # 真实网关并发压测（42 请求/轮）
python tools/decrypt_medusa_v5.py <capture.json> # 离线解密 X-Medusa 明文
python tools/verify_helios.py                    # X-Helios 复算对拍
```

- 需要真实网络与有效设备画像的用例（`GatewaySmokeTest`、`LoginGatewayTest`）在环境不具备时会失败或跳过（登录态用例用 JUnit `Assumptions` 跳过）。
- 真机对拍夹具 `logs/real_device_medusa.json` 不入库，缺失时 `RealDeviceOracleTest` 自动跳过。

## 文档索引

| 文档 | 内容 |
|---|---|
| [`docs/ARCHITECTURE.md`](docs/ARCHITECTURE.md) | 系统分层、模块职责、HTTP API、配置、已知边界 |
| [`docs/algorithms/SEVEN_HEADERS_SPEC.md`](docs/algorithms/SEVEN_HEADERS_SPEC.md) | 七神头逐头规格、现场写出点与实测台账（含 6.24 / 6.25 登录与 passport 修复） |
| [`docs/research/PASS_CRITERIA.md`](docs/research/PASS_CRITERIA.md) | PASS 谓词、分接口验收记录、阴性结果台账（§1–§28） |
| [`docs/research/ACADEMIC_PAPER.md`](docs/research/ACADEMIC_PAPER.md) | 学术研究论文：私有签名协议的纯算法重建、验证与登录态扩展 |
| [`docs/BRAINSTORM.md`](docs/BRAINSTORM.md) | 早期问题定义与决策台账（历史归档） |
| [`CHANGELOG.md`](CHANGELOG.md) | 版本变更记录 |

## 已知边界

- **`X-Neptune` / `X-Soter`**：7.4.9.32 真机不发送、无公开算法 → 不伪造输出。
- **`hashF13` branch**：服务端实现为 branch-12 专用，通过微调 `_rticket` 命中；不对非 12 分支真机样本做逐字节对拍。
- **自注册设备与播放直链**：自生成设备可通过搜索/榜单/推荐/剧集列表，但 `video_model` 播放直链要求服务端已注册的设备身份，新设备默认 `verified=false`。
- **`refreshToken`**：未实现自动刷新，登录态过期后需重新短信登录或 BYO 导入。
- **服务仅绑定本机**（`127.0.0.1:9091`），不对外暴露；请勿将其部署到公网。

## 参与贡献

欢迎 Issue 与 PR：请先阅读 [`CONTRIBUTING.md`](CONTRIBUTING.md)。
安全问题请参阅 [`SECURITY.md`](SECURITY.md)（请勿在公开 Issue 中披露敏感数据）。

## 许可与致谢

- 本项目以 **GPL-3.0** 发布，详见 [`LICENSE`](LICENSE)。
- `sign/MedusaV5FullEnvelope.java` 的算法移植自参考实现（`research/medusa-v5-ref/Signer.kt`，GPL-3.0-only），按其条款同样以 GPL-3.0 授权。
- 感谢公开的协议分析资料与开源社区（Frida、unidbg 等工具）为方法学研究提供的帮助；
  本项目不再包含任何第三方闭源二进制或未授权数据。
- 商标与第三方接口归其各自权利人所有，本项目与红果短剧官方无任何关联。

---

## 引用

如本项目对你的研究有帮助，可引用：

```bibtex
@misc{hongguo-short-drama,
  title  = {hongguo-short-drama: pure-algorithm reconstruction and verification of a mobile app request-signing protocol},
  year   = {2026},
  note   = {https://github.com/<your-account>/hongguo-short-drama}
}
```

> 本项目仅用于学术研究与安全学习，请勿用于商业用途或任何违反法律法规的场景。
