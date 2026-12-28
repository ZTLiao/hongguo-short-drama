# 系统架构与接口参考（纯算法 v04.10.03 签名）

> 2026-12-27 起生产签名后端为**纯 Java 算法**（`pure-algorithm-v04.10.03`）。
> 已从项目中彻底移除 unidbg / Unicorn2 依赖、ARM so 资产、原生探针和相关死代码；
> 运行期零 unidbg / 零 MuMu / 零 Frida / 零红果 App。
> 总览与快速开始见根目录 [`README.md`](../README.md)；学术论文见 [`docs/research/ACADEMIC_PAPER.md`](research/ACADEMIC_PAPER.md)。
> `docs/algorithms/SEVEN_HEADERS_SPEC.md`、`docs/research/PASS_CRITERIA.md`、`docs/BRAINSTORM.md`
> 为逆向过程历史台账，仅作算法来源参考。

## 1. 分层

```text
客户端 ──HTTP/1.1 :9091──> Spring Boot (HongguoDramaApplication)
                           ├─ controller/  HongguoController · DeviceController
                           ├─ service/     HongguoApiClient · DramaParser · SearchService
                           │               RankService · RecommendService · PlaylistService
                           │               LoginService · SessionService · CacheService · RateLimiter
                           ├─ sign/        PureMetasecV5Signer（生产签名器）
                           │               MedusaV5FullEnvelope（SM3 / hashF13 / xmxor / AesV3V5 / Helios 原语）
                           │               MetasecClassicHeaders（X-Argus / X-Gorgon / X-Ladon）
                           └─ config/      DeviceProfileService · DeviceProfileRegistry
                           │ 纯算法计算 X-Khronos / X-Helios / X-Medusa（683B raw）
                           │ + X-Argus / X-Ladon / X-Gorgon（52 hex），微调 _rticket 命中 branch 12
                           ▼
                 api5-normal-sinfonlinea.fqnovel.com（aid=8662, version_code=74932）
                 passport 短信登录（独立域名）：security.snssdk.com /passport/mobile/send_code/v1/ → /passport/mobile/sms_login/
                 登录态附加：/reading/bookapi/search/*、bookmall/*、read_history/*、bookshelf/*、/reading/user/*、
                 /reading/ugc/person/*、/novel/commentapi/user/*（播放 /novel/player/* 保持游客态）
```

## 2. 模块职责

| 包 | 职责 |
|---|---|
| `sign/PureMetasecV5Signer.java` | 生产签名器：对完整 URL 与 gzip body 计算 `X-Khronos`/`X-Helios`/`X-Medusa`（v04.10.03 完整设备信封、`field21=369`），微调 `_rticket` 最多 1024 次命中 `branch 12`，同步 `x-ss-stub`/`x-ss-req-ticket`；设备轮换后自动重建信封；`selfTest()` 纯计算，无外部进程依赖 |
| `sign/MedusaV5FullEnvelope.java` | V5 纯算法原语：`SM3`、`hashF13`（branch 12）、`xmxor`、`AesV3V5`、`proto()`、`helios()`；移植自 `research/medusa-v5-ref/Signer.kt`（GPL-3.0-only），公开合成夹具逐字节对拍通过 |
| `sign/MetasecClassicHeaders.java` | 经典三头纯算法：`X-Argus`（`le32(X-Khronos)` 4B base64，2026-12-28 真机抓包修正；旧 `[K&0xff,(K>>8)&0xff,0x30,0x6b]` 为 MuMu 样本时间戳过拟合）、`X-Ladon`（V5 `be32(ts)`，真机实测每请求随机，仅兼容性填充）、`X-Gorgon`（52 hex MD5+S-box 变换，公开参考向量逐字节对拍；真机为 `0404…` 新版格式）；`X-Neptune`/`X-Soter` 在 7.4.9.32 真机不发送且无公开算法，不伪造输出 |
| `config/DeviceProfileService.java` | 加载 `config/session.json`（`baseQueryRaw` 原始参数串 + `baseQuery` + `sessionHeaders` + `userAgent` + `apiHost`），脱敏摘要、设备身份指纹 `identityKey` 与 BYO 原子更新 |
| `config/DeviceProfileRegistry.java` | 设备画像自注册与轮换池（`config/devices.json`）：生成同源 `device_id`/`iid`/`cdid`/`klink_egdi` 与真机顺序 `baseQueryRaw`，按使用次数/失败次数自动轮换，优先已验证设备；生成设备需服务端注册才能通过 `video_model`，未验证前仅用于搜索/榜单/推荐/剧集列表 |
| `service/HongguoApiClient.java` | 统一发包：业务参数前置 + 真机原始设备 query（保留 `&&`、`+` 空格编码）→ gzip body → 登录态按需附加 → 纯算法签名（回写微调后的 URL）→ HTTP → 节流/缓存/退避/风控码识别 |
| `service/LoginService.java` | 登录闭环：`POST /api/login/sms/send`（`security.snssdk.com/passport/mobile/send_code/v1/?passport-sdk-version=5051455`，POST body = 业务表单 `mobile/type/unbind_exist` XOR(5) hex + `mix_mode=1` + `check_register=0` + `auto_read=0` + `account_sdk_source=app` + `passport_support_flow=` + `profile.getBaseQuery()` 设备公共参数，gzip 响应解压）→ `POST /api/login/sms/verify`（`/passport/mobile/sms_login/`，mobile/code XOR + `captcha`=mobile_ticket）→ 提取 Set-Cookie/uid/x-tt-token 持久化 `config/login.json`；passport 请求带纯算法 V5 签名头（真机该请求也走 FeatureInterceptor 签名）；兼容 BYO 导入、过期自动失效/refresh；**仅**对搜索/书城与登录后专属路径（read_history/bookshelf/user/ugc.person/commentapi.user）附加登录头，播放接口保持游客态 |
| `service/UserService.java` | 登录后专属接口（仅 `loggedIn=true` 可调，游客直接 400）：`/reading/user/info/v`（个人中心：uid=req_id、昵称、红果号、头像）、`/reading/bookapi/bookshelf/video/list/v`（我的收藏/书架）、`/reading/user/subscribe/list/v0/`（追更）、`/reading/bookapi/read_history/list/v`（浏览历史）、`/reading/user/wallet/account/info/v`（钱包） |
| `service/DramaParser.java` | 递归抽取多层级 `cell_data` / `video_data` / `query_result_v2` 为统一 `DramaItem` |
| `service/SearchService.java` | 主链路 `search/suggest/v`（纯算法 V5 签名）→ 次级 `search/tab/v` → 本地索引兜底（显式标注来源） |
| `service/RankService.java` | `/reading/bookapi/bookmall/cell/change/v`（免签，`cell_id=7470092475068071998&tab_type=26`） |
| `service/RecommendService.java` | `/reading/bookapi/bookmall/tab/v`（免签）+ 本地 sort/theme 过滤 + `/api/recommend/filters` |
| `service/PlaylistService.java` | 纯算法 V5 签名 + gzip body 调 `/novel/player/multi_video_detail/v1/` 拿完整剧集；`tracks()` 解析 `video_model`（兼容 JSON 字符串与 `video_list[]` 内 `main_url`/`backup_url`/`encrypt_info.spade_a`），不可用时 `available=false` 并负缓存 120s |
| `service/SessionService.java` | 会话状态脱敏展示与 BYO 注入，换会话清空业务缓存 |

## 3. HTTP API

响应统一包含 `ok`、`code`、`count`、`source`、`signed` 与 `data`/`items`；不伪造缺失数据。

| 方法 | 路径 | 参数 | 说明 |
|---|---|---|---|
| GET | `/api/health` | — | 服务状态、签名后端 `pure-algorithm-v04.10.03`、自检（含经典三头开关与 Neptune/Soter 状态）、登录态与脱敏画像 |
| GET | `/api/health/sign-test` | — | 纯算法 V5 签名自检 |
| GET | `/api/login/status` | — | 登录态状态、凭据有效期与附加路径清单 |
| POST | `/api/login` | `cookie`,`x-tt-token`,`uid`,`expiresAt`,`refreshToken` | BYO 导入真实登录凭据并持久化到 `config/login.json` |
| POST | `/api/login/sms/send` | `mobile` | 第一步：向红果 passport 请求短信验证码，缓存 `mobile_ticket`（10 分钟） |
| POST | `/api/login/sms/verify` | `mobile`,`code`,`mobileTicket`(可选) | 第二步：提交验证码完成登录，自动提取 cookie/x-tt-token/uid 并持久化 |
| POST | `/api/login/refresh` | — | 刷新登录态；无 refreshToken 时返回 `needsReauth=true` |
| POST | `/api/login/logout` | — | 清除登录态 |
| GET | `/api/me` | — | 登录后个人中心（`uid=req_id` 必须等于登录 uid，`uidMatches`）；`source=login:/reading/user/info/v` |
| GET | `/api/bookshelf` | — | 登录后我的收藏/书架（短剧），`source=login:/reading/bookapi/bookshelf/video/list/v` |
| GET | `/api/subscribe` | `offset`,`limit` | 登录后我的追更，`source=login:/reading/user/subscribe/list/v0/` |
| GET | `/api/history` | `offset`,`limit` | 登录后浏览历史，`source=login:/reading/bookapi/read_history/list/v` |
| GET | `/api/wallet` | — | 登录后钱包/账户资产，`source=login:/reading/user/wallet/account/info/v` |
| GET | `/api/session/status` | — | 签名就绪、签名计数、登录态与脱敏设备摘要 |
| POST | `/api/session/update` | `deviceQuery`,`sessionHeaders`,`apiHost`,`baseQueryRaw` | BYO 注入设备与会话凭证，原子落盘并清缓存 |
| GET | `/api/device/status` | — | 设备池清单、当前激活设备、轮换策略与 `verified` 标记 |
| POST | `/api/device/register` | `count`(1–10) | 自注册 1–N 个新设备画像并激活（默认未验证） |
| POST | `/api/device/rotate` | `reason`(可选) | 轮换到下一台已验证设备；无其他已验证设备时生成新候选 |
| POST | `/api/device/select` | `id` | 手动激活指定设备 |
| POST | `/api/device/verify` | `id`,`verified` | 标记设备是否通过播放直链验证 |
| DELETE | `/api/device/{id}` | — | 从池中移除设备（至少保留 1 台） |
| GET | `/api/search` | `q`,`limit`(≤50) | 搜索短剧，`source=pure-v5:/reading/bookapi/search/suggest/v`；登录后自动带登录态 |
| GET | `/api/rank` | `board`,`offset`,`limit`(≤50) | 榜单，`source=unsigned:/reading/bookapi/bookmall/cell/change/v`；登录后自动带登录态 |
| GET | `/api/recommend/filters` | — | 过滤维度清单 |
| GET | `/api/recommend` | `sort`,`theme`,`gender`,`days`,`setting`,`background`,`offset`,`limit` | 推荐，`source=unsigned:/reading/bookapi/bookmall/tab/v`；登录后自动带登录态 |
| GET | `/api/playlist` | `seriesId`,`limit`(≤200) | 在线播放列表，`source=pure-v5:/novel/player/multi_video_detail/v1/`，返回完整 `episodes` |
| GET | `/api/playlist/tracks` | `seriesId`,`vids`,`limit`(≤5) | 纯算法 V5 获取真实 `mainUrl`/`backupUrl`/`spadeA`（`available=true`）；上游异常时诚实降级为 `available=false`、各字段显式 `null` |

## 4. 配置与运行

- `pom.xml`：仅 Spring Boot 2.6.3 + fastjson + commons-codec（无 unidbg / Unicorn2 / JitPack）；
- `src/main/resources/application.properties`：网关、经典三头、节流、重试与设备池轮换参数；
- `config/session.json`：从红果 7.4.9.32 真实抓包生成的设备画像（`baseQueryRaw` 与 `sessionHeaders`）；不入库，脱敏模板见 `config/session.example.json`；
- `config/devices.json`：设备池（种子抓包设备 + 自注册候选），不入库；
- `config/login.json`：可选的真实登录凭据（不入库，由 `/api/login/*` 写入）；
- 启动：`bash tools/run_server_supervised.sh`（带 9091 端口预检与异常重启看护，日志默认写入 `logs/server_supervised.log`，可用 `SERVER_LOG` 覆盖）；
- 验收压测：`python tools/soak_test.py --rounds 10 --workers 8` 或 `--duration 75 --workers 6`（有界在途请求，全部走真实网关）；
- 可选工具：`tools/decrypt_medusa_v5.py`（离线解密 X-Medusa）、`tools/verify_helios.py`（X-Helios 对拍）、`tools/capture_session.js`（真机 BYO 抓包辅助，非运行期依赖）。

## 5. 已知边界

- **`X-Neptune` / `X-Soter`**：7.4.9.32 真机不发送这两个头（旧版 6.8.1.32 为 12/120 字符诊断头），无公开生成算法；本项目不伪造输出，`/api/health` 明确标注 `not-emitted-in-74932`。
- **自注册设备与播放直链**：自生成 `device_id`/`iid`/`cdid`/`klink_egdi` 可通过搜索/榜单/推荐/剧集列表，但 `video_model`（播放直链）要求服务端已注册的设备身份三元组；新生成设备默认 `verified=false`，轮换策略优先已验证设备，需通过真机/官方注册取得有效身份后再用 `/api/device/verify` 标记。
- **短信登录**：需用户自有手机号完成真实短信验证码。`POST /api/login/sms/send` 已纯服务端跑通（188****3560 实测 `ok=true`）：URL `security.snssdk.com/passport/mobile/send_code/v1/?passport-sdk-version=5051455`，POST body = 业务表单（`mobile/type/unbind_exist` XOR5 hex、`mix_mode=1`、`check_register=0`、`auto_read=0`）+ `account_sdk_source=app` + `passport_support_flow=` + 设备公共参数（`profile.getBaseQuery()`）；响应 gzip 需解压；`/api/login/sms/verify` → `/passport/mobile/sms_login/` 契约同样通过（错码实测 `1203`）。真机登录成功后的凭据也可经 `/api/login` BYO 导入；无 refreshToken 时过期只能重新验证码登录或 BYO 导入。

## 6. 安全与脱敏

`config/session.json`、`config/login.json`、`config/devices.json` 加入 `.gitignore`；日志中 `device_id/iid/cdid/x-tt-token/cookie` 一律脱敏；服务仅本机绑定，不对公网暴露。
