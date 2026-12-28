# 红果短剧纯服务端模拟 · 头脑风暴与决策台账

> **归档说明（2026-12-27 21:25）**：目标已达成，unidbg 已移除；最终架构见 `docs/ARCHITECTURE.md`。
> 下文保留决策过程记录。

> 日期：2026-12-27 · 目标：脱离 MuMu/Frida 常驻依赖，以纯服务端方式模拟 Android 红果短剧（`com.phoenix.read`, aid=8662）在线播放列表，覆盖**搜索、榜单、推荐**与**剧集/播放直链**。

## 1. 问题定义与 PASS 判据

### 1.1 业务边界（在线播放列表）

| 能力 | 红果原生接口 | 来源 |
|---|---|---|
| 搜索 | `GET /reading/bookapi/search/tab/v` | hongguo.py `search()` |
| 榜单（推荐/热播/新剧） | `GET /reading/bookapi/bookmall/cell/change/v` | hongguo.py `rank()` |
| 推荐/筛选/最新上架 | `POST /reading/distribution/category/landpage/v` | hongguo.py `browse()/latest()/filters()` |
| 在线播放列表（剧集） | `POST /novel/player/multi_video_detail/v1/` | hongguo.py `get_episodes()` |
| 在线播放列表（清晰度直链 + spade_a） | `POST /novel/player/multi_video_model/v1/` | hongguo.py `get_video_tracks()` |

### 1.2 PASS 谓词（先于一切实验写死）

```text
PASS(r) ⟺ HTTP 200
        ∧ 响应 code == 0
        ∧ 真实业务条目数 > 0（search/rank/recommend/episodes/playlist 各自 > 0）
        ∧ 签名头 X-Argus/X-Gorgon/X-Ladon/X-Khronos 由本进程 unidbg 现场产出
        ∧ 进程运行期间不依赖 MuMu / frida-server / 红果 App 常驻
```

**不算通过**：签名结构像真机、unidbg 执行无异常、网关错误码从 A 变成 B、返回空 data 但 HTTP 200（红果网关会静默拦截无签名请求，返回 200 + 空 body）。

**关键排除码**：`ILLEGAL_ACCESS`（设备/身份风控）、`ATP`/`10001`（签名或参数形态不匹配）、登录态失效（cookie/x-tt-token 过期）、空 body（签名缺失）。

## 2. 参考项目拆解

### 2.1 taobao-search-unidbg（工程架构范本）

- Spring Boot 2.6.3 + unidbg 0.9.8（fork 源码编译）+ Unicorn2 后端；
- 分层：`config/`（设备画像与常量）、`sign/`（SignContext / SecurityGuardEngine / SignHealth）、`jni/`（unidbg 补环境）、`service/`（HTTP 客户端/业务/会话）、`controller/`（`/api/*`）、`model/`；
- 核心经验：**同源性**（设备画像、签名输入、HTTP 头、业务参数来自同一 profile）、**单签名线程持有模拟器**、**持久化授权缓存独立于构建产物**、**健康探针分层**。

### 2.2 zhangbaio/hongguo（业务与算法范本）

- 完整链路：`search/rank → series_id → multi_video_detail → vid → multi_video_model → main_url + encrypt_info.spade_a → AES-128-CTR 离线解密`；
- 视频解密已 100% 纯 Python 离线复现（`unwrap_spade` 纯字节变换 + CENC senc 读 base_iv）；
- **核心局限**：`X-Argus/X-Gorgon` 必须靠 MuMu12 + 红果 App + frida-server 16.x 的 `oracle.js` hook `NetworkParams.tryAddSecurityFactor` 现场签名；token 过期需重抓包 `extract_config.py`。

### 2.3 参考仓库内隐藏的关键资产（决定性）

`research/hongguo-ref/docs/红果metasec签名-离线攻关接力-20260630.md` 与 `unidbg-sign/README.md` 给出已端到端验证的突破口：

> 红果（aid=8662）与番茄海外（`com.dragon.read.oversea.gp`, aid=1967）共用 fqnovel 后端与 metasec 签名体系；fqnovel 网关**只验签名本身有效，不做 app↔证书强绑定**。
> 番茄海外 `libmetasec_ml.so` 签名入口 `0x168c80` 已在 unidbg 中跑通并产出完整七神签名（`X-Argus/X-Gorgon/X-Helios/X-Khronos/X-Ladon/X-Medusa/X-Neptune`），hongguo.py 零改动仅替换 `SIGN_SERVER` 即完成 `search → multi_video_model → 下载真实 MP4` 全程脱离 App/Frida。

资产来源：`research/fqnovel-unidbg/src/main/resources/com/dragon/read/oversea/gp/`
（`lib/libmetasec_ml.so`、`lib/libc++_shared.so`、`other/ms_16777218.bin`、`apk/番茄小说_6.8.1.32.apk`）。

## 3. 局限 → 对策矩阵

| # | zhangbaio/hongguo 局限 | 本工程对策 | 验证方式 |
|---|---|---|---|
| 1 | 签名依赖模拟器 + App + Frida 16.x | **unidbg 跨 app 签名引擎**：ARM64 + Unicorn2 加载番茄海外 `libmetasec_ml.so`，直调 `0x168c80`，单签名线程串行产出七神头；给红果 aid=8662 请求签名 | `SignHealth` 自检 + 真实网关 `code=0` |
| 2 | `x-tt-token`/cookie 过期需手动重抓包 | `SessionService`：配置持久化 `config/session.json`、BYO 注入、过期识别 + 可选 MuMu `/grab` 半自动刷新（不作为运行期依赖）、游客态回退 | `/api/session/status` + 过期重登流程 |
| 3 | `SIGN_SERVER` 与设备参数强耦合、易错配 | `DeviceProfileService` 保证**同源性**：`base_query`、`x-ss-stub`、`x-ss-req-ticket`、UA、签名 header 输入同源；签名引擎自用番茄证书不改红果设备身份 | 签名输入与实际发包逐字段一致性检查 |
| 4 | 高频请求触发风控/封禁 | 令牌桶节流 + 抖动、多级 TTL 缓存（搜索 10min/榜单 30min/剧集 6h/直链 5h）、列表类接口免签卸载签名压力、退避重试 | 单变量 A/B 与错误码台账 |
| 5 | 低清晰度 bytevc2 需兼容解码器 | 播放列表默认选 1080p（HEVC/bytevc1），返回全部清晰度轨道与 `spade_a`，供调用方按需选择；预留离线解密/串流接口 | `quals` 轨道结构校验 |
| 6 | 逆向资产散落、无工程化沉淀 | 逆向工程统一落在 `C:/projects/rea-projects/hongguo-re`（APK、so、frida 脚本、抓包样本、逆向文档），服务端工程仅保留运行必需资产 | 目录清单 |

## 4. 架构草图

```text
HTTP 客户端 / 浏览器
        │  /api/search  /api/rank  /api/recommend  /api/playlist  /api/health
        ▼
Spring Boot (HongguoDramaApplication)
 ├─ controller/  HealthController · DramaController · SessionController
 ├─ service/     HongguoApiClient · SearchService · RankService · RecommendService
 │               PlaylistService · SessionService · RateLimiter · CacheService
 ├─ sign/        MetasecSigner · SignContext · SignHealth · SignatureResult
 ├─ jni/         MetasecJni（unidbg ARM64 + Unicorn2 + MS.b 回调 + IOResolver）
 └─ config/      DeviceProfileService · HongguoConstants · SessionStore
                 │  单签名线程持有模拟器
                 ▼
        unidbg: libmetasec_ml.so @ 0x168c80
        (ms_16777218.bin 证书 + libc++_shared.so)
                 │  X-Argus / X-Gorgon / X-Ladon / X-Khronos / ...
                 ▼
        https://api5-normal-sinfonlinea.fqnovel.com
        (base_query 自洽 + x-ss-stub + cookie/x-tt-token)
```

## 5. 分阶段执行计划

- **P0 头脑风暴**：本文件 + `ARCHITECTURE.md` + `PASS_CRITERIA.md`。
- **P1 签名引擎**：搭建 Spring Boot + unidbg 0.9.9/Unicorn2，资产落位，签名自测产出七神头。
- **P2 真机画像与逆向资产**：启动 MuMu → 确认/安装红果 App → 提取 APK/so → 抓真实设备参数与 token → `C:/projects/rea-projects/hongguo-re`。
- **P3 业务闭环**：实现搜索/榜单/推荐/播放列表 API、会话持久化、节流缓存、过期重登。
- **P4 验收**：按 PASS 谓词逐接口端到端校验，回归测试、文档与脱敏收尾。

## 6. 风险与回退

1. **跨 app 签名被网关收紧**：若 aid=1967 证书签 aid=8662 请求被拒，回退到红果自身 `libmetasec_ml.so + 0x27d288`（文档 §7 已确认入口与调用约定），并在 MuMu 侧通过 Frida 抓 `.msp` 状态或 get_token 换证补齐 bootstrap；仍保留 MuMu 签名服务作为应急后端。
2. **无红果 token / 游客态被风控**：`config/session.json` 支持 BYO 注入；MuMu 可用时 `tools/grab_session.py` 从 App 自然请求抓取；游客态用设备池参数降级。
3. **unidbg 在 Windows 上 Unicorn2 加载失败**：`unidbg-unicorn2:0.9.9` 自带 `natives/windows_64/unicorn.dll`；JDK17 需 `--add-opens java.base/java.lang=ALL-UNNAMED`。
