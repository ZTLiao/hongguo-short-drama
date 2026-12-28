# PASS 判据与健康探针（红果 7.4.9.32 实测版）

> **归档说明（2026-12-27 21:25）**：unidbg 已移除，最终 PASS 判据为「纯算法 V5 签名 +
> `HTTP 200 ∧ code=0 ∧ 真实业务条目数>0 ∧ 运行期不依赖 MuMu/Frida/红果 App」；
> 全接口最终验收见 `docs/ARCHITECTURE.md` 与 `tools/soak_test.py`。下文为过程台账。

> 七神头逐头规格、现场写出点与游客态/登录态分层见 [`docs/algorithms/SEVEN_HEADERS_SPEC.md`](../algorithms/SEVEN_HEADERS_SPEC.md)（方法对标 `taobao-search-unidbg`）。
> 当前阶段：游客态全绿 + **登录态已实测落地**（2026-12-28，§27）；两层分别验收、不互相顶替。
> 架构基准：**以 `armeabi-v7a`（红果 7.4.9.32 唯一 ABI）为准**；MuMu x86_64 仅作当前无 ARM 真机时的临时取证/测试台，不作为最终签名真值或 PASS 判据。`libs/arm64/`（7.2.5.32）与 `tools/Hg64Probe.java` 仅为版本对照；生产跨 app 签名器 `MetasecJni` 保持 arm64-v8a `for64Bit()` 以满足游客态现有 5 项 PASS，但不替代 7.4.9.32 七神头基准。

## 1. 全局 PASS 谓词

```text
PASS(r) ⟺ HTTP 200
        ∧ j.code == 0
        ∧ 真实业务条目数 > 0
        ∧ 签名头来自本进程 unidbg（X-Argus/X-Gorgon/X-Ladon/X-Khronos 齐全）
        ∧ 运行期不依赖 MuMu / frida-server / 红果 App
```

## 2. 分接口 PASS 明细（2026-12-27 新 MuMu v1 画像 · 停止 Frida 后实测）

当前画像：MuMu 独立实例 v1（`127.0.0.1:16416`），`22041211A` / Redmi / Android 12，红果 7.4.9.32，短剧在模拟器内可正常加载播放（`capture/mumu6.png`）。

| 接口 | 真值来源 | 签名 | 实测结果 | PASS |
|---|---|---|---|---|
| `GET /api/search?q=影剧` | `/reading/bookapi/search/suggest/v` | unidbg | `code=0`，`query_result_v2` 真实剧集，服务返回 2 条去重条目 | ✅ |
| `GET /api/rank?board=recommend` | `/reading/bookapi/bookmall/cell/change/v` | 免签 | `code=0`，10 条真实剧集 | ✅ |
| `GET /api/recommend?sort=hot` | `/reading/bookapi/bookmall/tab/v` | 免签 | `code=0`，6 条真实剧集（首条《豪情在天：我觉醒SSS异能》） | ✅ |
| `GET /api/playlist?seriesId=7719494300257504318` | `/novel/player/multi_video_detail/v1/` | unidbg + gzip body | `code=0`，`title=豪情在天：我觉醒SSS异能`，`episodeCnt=341`，返回 200 集 | ✅ |
| `GET /api/health` | 本地 | — | `ok=true`，`signBackend=unidbg-native-armeabi-v7a`，6 头新格式签名自检通过 | ✅ |
| `GET /api/playlist/tracks` | `/novel/player/multi_video_model/player/v1` | unidbg + gzip body | 网关静默空响应；`available=false`，`mainUrl/spadeA=null` | ⚠️ 未达 PASS（诚实降级） |

`mvn -B test` 全部 6 个测试通过（`MetasecSignerTest` + `GatewaySmokeTest` 5 项）；停止新 v1 上 frida-server 与抓包脚本后 REST 端点复验全部保持 PASS，运行期零 MuMu/Frida 依赖。

## 3. 7.4.9.32 关键对齐点（踩坑台账）

1. **URL 逐字节同源**：业务参数在前、设备公共参数在后；必须保留 `is_64_device=true&&host_abi=...` 空值占位与 `rom_version=coloros__V417IR+release-keys` 的 `+` 空格编码。使用 `config/session.json` 中的 `baseQueryRaw`，仅动态替换 `_rticket`。
2. **不要二次 URL 编码**：`HongguoApiClient.buildUrl` 已对 `extraQuery` 编码，调用方传入明文 `query`。
3. **gzip 请求体**：7.4.9.32 的 player 系列 POST 使用 `content-encoding: gzip`，`x-ss-stub = MD5(实际发送的 gzip 字节).toUpperCase()`。
4. **签名输入排除 OkHttp 后加头**：`content-type` 由 BridgeInterceptor 在 `NetworkParams.tryAddSecurityFactor` 之后追加，不进入签名输入；空值头（`cookie: ""`、`x-tt-token: ""`）不发送也不参与签名。
5. **单签名线程**：同一 JVM 内多模拟器并发会产生空签名，`MetasecSigner` 使用专用线程串行持有 unidbg。

## 4. 分层健康探针

1. **本地签名层**：`GET /api/health/sign-test` 验证 8 头齐全、熵正常、URL 差异、`X-Khronos` 接近当前秒时间戳。
2. **同源层**：`DeviceProfileService` 校验 `aid/device_id/iid/cdid/klink_egdi` 与 UA、签名输入头一致；`x-ss-stub == MD5(body 字节).toUpperCase()`。
3. **传输层**：HTTP/1.1 + `Accept-Encoding: gzip` + 请求体按需 gzip；不改写已签名头。
4. **上下文层**：搜索走 `search/suggest/v`；榜单 `cell_id=7470092475068071998&tab_type=26`；推荐 `offset=0&tab_type=-1`；播放详情 `biz_param.source=7&screen_width_px=900&series_id=<sid>`。
5. **解析层**：搜索取 `data.query_result_v2[].video_data`，榜单取 `data.cell_view.cell_data[*].video_data`，推荐取 `data.tab_item` 递归，播放列表取 `data.<series_id>.video_data.video_list`。

## 5. 阴性结果台账（防止重走）

- **无签名请求**：红果返回 HTTP 200 但 body 为空（静默拦截），不算通过。
- **红果自身 metasec `0x27d288` 在 fresh unidbg**：`MS.b` 不返回证书（op 16777218 不触发），`.msp_SHA1(aid)` bootstrap store 不存在时 sign 返回 null → 采用跨 app 番茄海外证书链路替代。
- **番茄 offset `0x168c80` 直接套红果 so**：落点偏进函数中段崩溃（OLLVM/VM build 专属），不可混用。
- **`/reading/bookapi/search/tab/v`**：7.4.9.32 真机签名、Frida 新签名、unidbg 跨 app 签名三者均返回 `code=101144 网络异常请稍后重试`，App 界面出现官方滑块验证码；按合规纪律不绕过，改走未触发风控的 `search/suggest/v`。
- **`/novel/player/multi_video_model/player/v1`、`/novel/player/multi_video_model/v1/`、`/novel/player/video_model/v1/`（已定位为服务端侧门控，非请求构造问题）**：
  - 累计 56 + 16 + 8 = 80 种 body/gzip/stub/签名头组合均为 HTTP 200 空 body；
  - 已从真机 Frida 抓到 `/novel/player/video_model/v1/` 的**完整原始请求**（URL、14 个头、真机 6 头签名、gzip 明文 body），并验证 `x-ss-stub == MD5(gzip body)`（OS=0、level 6，216 字节，与抓包 `CD427B9F...` 完全一致）；
  - 零修改严格重放该真机请求：在**主机（curl_cffi HTTP/2 / curl HTTP/1.1）**与**MuMu 设备本机（/system/bin/curl，同 IP 同 BoringSSL 栈）**均返回 `HTTP 200 + Content-Length: 0 + X-Dsa-Origin-Status: 200`，即源站主动返回空体；
  - 清空 App 数据获取全新 `cdid/klink_egdi` 后重放仍空；4 个不同热门 vid × 2 种 `content_type` 组合均空；设备 App 自身也在播放页显示「网络错误，请稍后重试」。
  - 结论：该接口当前由服务端侧限制（非签名、非 gzip、`x-ss-stub`、非客户端 TLS/QUIC 传输、非设备画像问题），不绕过；`/api/playlist/tracks` 保持 `available=false`、`mainUrl/spadeA=null` 的诚实降级。
- **新 MuMu v1 复核（推翻"服务端全局门控"的旧定性，精确定位为签名协议版本门禁）**：
  - 旧 MuMu v0 `adb offline` 且 App 播放页显示「网络错误」；Android Studio AVD 为 x86_64，7.4.9.32 仅含 `armeabi-v7a`，安装报 `INSTALL_FAILED_NO_MATCHING_ABIS`；新建 MuMu 独立实例 v1 后短剧正常加载播放（`mumu6.png`：《豪情在天：我觉醒SSS异能》第 2 集）。
  - 新 v1 真机签名严格重放同一 `/novel/player/multi_video_model/player/v1` 请求 → `HTTP 200 len 69092`，含 `video_model` / `main_url` / `encrypt_info.spade_a`（`capture/vm_mumu1_oracle.json`）；说明服务端对该设备/该请求**不**门控。
  - 逐头 A/B：单独替换任一真机头均 `len 0`；一次性替换 `X-Argus+X-Ladon+X-Gorgon+X-Helios+X-Medusa` 五头 → `len 69493` 直链（`capture/vm_ab_X-Argus_X-Ladon_X-Gorgon_X-Helios_X-Medusa.json`）；`X-Khronos/X-Neptune/X-Soter` 不影响。
  - **决定性格式差异**：7.4.9.32 真机 `X-Argus`/`X-Ladon` 均为 base64 8 字符的**短 token**（如 `dW4waw==`、`59QN+g==`，解码 4 字节），番茄海外 6.8.1.32 跨 app unidbg 为旧版 240 字符 Argus / 48 字符 Ladon。用 `tools/probe_identity_ab.py` 把 harness 身份切为 `com.phoenix.read / 74932 / 7.4.9.32 / uid=10041` 后，签名长度与格式完全不变（240/48/880），`video_model` 仍 `len 0`。⇒ **门禁在 metasec 签名协议版本，而非身份参数、设备画像、gzip/stub 或传输层。**
  - 新 v1 设备 metasec store 已导出到 `C:/projects/rea-projects/hongguo-re/capture/msdata_v1/`；`.msp_092fde7a...`/`.msp_589c2233...` 与参考文档 7.2.5.32 同名（设备稳定态）。纯离线补齐直链需跑红果自身 7.4.9.32 `libmetasec_ml.so`（32 位）的新版签名入口 + 复现 `.msp` bootstrap / `get_token` 设备态，属研究级深逆，不伪造直链。
- **`/reading/distribution/category/landpage/v`**：返回 404；7.4.9.32 推荐真值已由 `bookmall/tab/v` 覆盖。
- **列表/榜单接口默认免签**：红果实测不校验 X-Argus；强制签名反而增加签名后端压力，仅在收紧时开启。

## 6. 2026-12-27 11:18 阶段结论：lv 句柄来源与当前边界

- `tools/Hg32Probe.java` 此前 `+0x2013b0`/`+0x11275c` 的 `0x9ccca660` 未映射读是探针默认传入的**假 `lv`**（`2630657632`）被 native 直接解引用，不是 VM 上下文被污染；详见 `docs/algorithms/SEVEN_HEADERS_SPEC.md` §6.2 勘误与 A/B 台账。
- 真机确认 `lv = ms.bd.c.b3.a.a`（`h5.a`），由 native 通过 `h5.a(J)V` 在签名路径上交付；单变量 A/B（`tools/probe_lv0_ab.py`）为 native 自行重建提供了直接证据。
- unidbg 侧 `0x4000001` 返回 `true`，但 `0x1000003`/`0x4000002`/`0x3000003` 与 254 条回调顺序回放仍不足以产出 `lv`（`deliveredLv=0`）；故 `/api/playlist/tracks` 的 7.4.9.32 原生新版头仍保持 `available=false` 诚实降级，不伪造直链。
- 取证 frida-server 已全部停止，纯服务端游客态 `mvn -B test` 6/6 通过；登录态继续后置。

## 7. 2026-12-27 12:04 阶段结论：armeabi-v7a 原生签名已服务化，video_model 仍诚实降级

- 全量 `/proc/<pid>/maps` 指针重定位后，红果 7.4.9.32 `armeabi-v7a` 原生 `0x3000001` 现场在 unidbg 中稳定产出新版 6 头（12 项），任意新 URL 服务端实测 `code=0`；生产签名器 `Metasec32Signer` 已接入 `HongguoApiClient` 作为默认后端，`/api/health` 显示 `unidbg-native-armeabi-v7a`、`newFormatArgus=true`。
- 停止 frida-server 后纯服务端 `mvn -B test` **6/6 通过**，搜索/榜单/推荐/播放列表详情均为真机同源画像 + 原生现场签名。
- `video_model` 单变量 A/B 精确锁定 `X-Helios`/`X-Medusa` 为最后两道门禁（`X-Argus`/`X-Gorgon`/`X-Ladon` 已通过）；根因是 `get_token` 服务端会话令牌未进入 guest 全局态，路线 B 仍待完成。`/api/playlist/tracks` 保持 `available=false`，不伪造直链。
- Unicorn2 坑：同 JVM 多 emulator 时禁止调用 `emulator.close()`，否则 `unicorn.dll` 在 `nativeDestroy` 崩溃；改用启动自检重试并不关闭失败实例。
- 登录态继续后置，不混入游客态判据。

## 8. 2026-12-27 12:40 阶段结论：X-Helios / X-Medusa 根因定量锁定

- 同会话同步抓取 `lv` 图 + oracle + `.msp/.mss` store，guest 6 头与真机仍差 `4f000000` 周期异或掩码；**同 guest 配置连续两次签名自身也相差 `07000000` 周期掩码**，证明差异来自每进程会话密钥而非算法实现错误。真机该密钥由 `MS.b(0x30001)` `get_token` 76B protobuf（含 64B 令牌）下发，guest 未执行 `get_token`。
- 64B 令牌不落 `.msp/.mss`、`libmetasec_ml.so` rw- 段或全量 rw- 内存；`soData` 全局段移植与 `0x1000022|sdi` 注入 76B 响应均为阴性。下一步需定位 native 消费 76B 响应的写点并定点注入会话态（路线 B）。
- 生产服务游客态 6/6 PASS 不受影响；`/api/playlist/tracks` 保持 `available=false` 诚实降级，不伪造直链；登录态继续后置。

## 9. 2026-12-27 13:00 阶段结论：时间戳分量已量化，Medusa 长度缺口收窄

- `X-Argus` 首字节 == `X-Khronos & 0xff`；`X-Medusa` 前 20B 每 4B 字首字节 == `(X-Khronos & 0xff) ^ 0x05`。历史「掩码」`4f000000`/`7d000000`/`07000000` 均为双方 `X-Khronos` 低字节异或。`Hg32Probe -Dfaketime` 可确定性控制 guest 时间。
- 仅对齐时间戳（含 `X-Khronos` 替换与当前时刻全新请求）不能通过 `video_model`；`X-Medusa` 真机 928–951B vs guest 818–823B 恒定差 110–130B，回调顺序回放无影响，指向缺失的 64B `get_token` 会话状态块。
- 游客态 6/6 PASS 不受影响；`/api/playlist/tracks` 保持 `available=false`，不伪造直链；登录态继续后置。

## 10. 2026-12-27 13:20 阶段结论：X-Medusa 全局恒长与路线 B 阴性对照

- 真机 `mumu1-capture.log` 所有接口（含 app_log / video_model / client_report）`X-Medusa` 解码长度恒为 925–929B，与请求无关 ⇒ 全局会话/risk blob。真机 vs guest 前 24B 低 2B 完全一致、高 2B 异或 `eb 05` 周期，word 6 起密文发散；缺口 ~102–128B 位于加密会话载荷区。
- `-Dfullinit`（0x1000003→0x2000001→0x4000001）、`-Dstrictsodata`（可验证指针+标量搬运）、4000 节点全种子图（`tools/dump_lv_at_vm_full.py`）、`-Dfaketime` 对齐 oracle 时间戳均为阴性；guest 3 个 `bionic_clone` 线程阻塞在 futex，未触发 `MS.b(0x30001)`。64B token 及其哈希在 `lv_vm_graph.json` 节点与 `soData` 中均无命中。
- `Hg32Probe -Dcallstack` 修正 `MS.b` 原生栈回溯：`so+0x1cd5e3` 为真实返回帧，`lr=so+0x1cd661` 是 JNIEnv stub 误导值。MuMu x86_64 上 native backtrace 全落在 `libndk_translation` JIT 匿名段，不能直接映射 ARM32 so 偏移。
- 纯服务端 `mvn -B test` 6/6 通过（NO_FRIDA）；`/api/playlist/tracks` 保持 `available=false`，登录态继续后置。
- **长运行稳定性风险**：12:03 启动的 `spring-boot:run` 在连续运行 1h18m、经历多次 `video_model` 签名重试后于 13:21 退出，末尾为 `/build/unicorn/qemu/exec.c:837 assertion failed: map->sections_nb < (-(int)uc->init_target_page->mask)[ERROR]`（Unicorn2 内存映射段累积断言）。因同 JVM 多 emulator 时禁止 `emulator.close()`，不能简单热重建；已重启服务并复验 `/api/health`（`signBackend=unidbg-native-armeabi-v7a`, `signatureValid=true`, `newFormatArgus=true`, `initAttempts=3`）。后续需给 `Metasec32Signer` 增加子进程隔离或签名次数上限/进程级重启策略。

## 11. 2026-12-27 13:40 阶段结论：X-Helios / X-Medusa 头部公式闭环，仅剩会话态注入

- 66 条真机样本 + guest 同现场逐字节验证：`X-Medusa` 前 24B 精确公式为 5 个 `(K&0xffff)^C_i || TAG_i` 字 + `2B random || 0x0001`，`C=[0x0005,0x4b2d,0x7549,0xb53f,0x6d22]`、`TAG=[0x306b,0x7fa1,0x3d28,0x9e47,0xfc3d]`；`X-Argus = [K&0xff,(K>>8)&0xff,0x30,0x6b]`；`X-Helios` 为 36B 每请求加密令牌，guest 长度/随机性一致。
- 单文件 A/B 排除 `.mss_4426` 风险列表增长（33620B→105362B）为 `X-Medusa` 长度差来源（822/823B 不变）；~104B 缺口确认为 `get_token` 会话态。
- 静态定位 `0x1c23a0 → 0x1cc600 → 0x1cc7fc(MS.b(0x30001)) → 0x1cc814(vtable[0x2ac])` 为唯一令牌消费链，guest 中 0 次命中；`-Dcallgt` 合成调用推进到 `0x1cc744` 后在 `0x1ce512` vtable 失败，`-Dgtinject` 已备好 76B 响应注入点。
- 配对抓图（图+oracle+msstate 同刻）+ 3500 节点全种子图均为阴性；`msstate_v1 + config/metasec32/lv_vm_graph.json` 基线出现间歇性 `X-Neptune(-10)`/null，需纳入稳定性治理。
- 纯服务端 `mvn -B test` **6/6 通过**（NO_FRIDA）；`/api/playlist/tracks` 保持 `available=false`，登录态继续后置。

## 12. 2026-12-27 14:38 阶段结论：路线 B 原生 get_token 链闭环，~104B 缺口归因设备绑定会话态

- **突破**：修正 `allocStdString` 的 `[buf+8]=len` / `[buf+12]=cstr` 布局（反汇编 `0x1ee2a0` 的 `ldrd r2,r1,[r0,#8]`）与 `stack0[0]=s0, stack0[4]=0` 约束后，guest 原生 `0x1c23a0 → 0x1cc600 → 0x1cc7fc(MS.b(0x30001)) → 0x1cc814(vt[0x2ac]) → 0x1cc838(vt[0x2b4])` 首次完整运行，`[MS_DISPATCH] r0=0x30001`、`[CALLGT] ret=200`。
- **同会话四元组**：`dump_lv_at_vm_paired.py` 同刻抓 `lv_vm_paired_graph.json`（1200 节点）+ `lv_vm_paired_oracle.json`（video_model，`X-Medusa` 933B）+ `lv_vm_paired_gt.json`（`req=964B, resp=76B`）+ `msstate_paired/`。
- **因果 A/B（阴性）**：注入匹配对（964B req + 76B resp）后 guest `X-Medusa` 仍 820–824B；换 `msstate_paired` 仍 824B；同会话图自身 guest 8/8 `[SIGN] null`。⇒ 排除令牌载荷、时间戳、回调顺序、风险列表四项变量，剩余缺口为设备/TEE 绑定会话密钥或原生后台风险态。
- 取证 frida-server 已停止；纯服务端 `mvn -B test` **6/6 通过**（NO_FRIDA）；`/api/playlist/tracks` 保持 `available=false`，登录态继续后置。

## 13. 2026-12-27 14:55 阶段结论：同会话 64B 令牌真实落点闭环，缺口归因为 TEE 会话态；稳定性治理落地

- 补齐 `tools/Hg32Probe.java` 14:48 遗留的 `pickGtCallback(String)` 编译断点，修正 `locateToken` 逐页扫描与 `-Dgtpair` 优先级；同会话 76B/64B 令牌首次逐字节落到 guest 堆 `0x128c9190`，经 ByteDance 字符串句柄 `0x121a25a0` 被原生 `0x1cc838` 消费（ret=200）。
- 因果 A/B 仍为阴性：`X-Medusa` 保持 821–825B（真机 933B），`lv+0x14=HOLDER` 注入与配对图零补丁均 null，端到端新鲜 `video_model` POST `HTTP 200 len=0` ⇒ ~104B 缺口确认为设备/TEE 绑定原生会话密钥态，非令牌载荷。`/api/playlist/tracks` 继续 `available=false`，登录态继续后置。
- `Metasec32Signer` 增加单 guest 签名上限轮转（默认 300，`retiredGuests`/`guestSignCount` 可观测）与 `tools/run_server_supervised.sh` 进程级重启看护；`mvn -B test` 6/6 PASS。

## 14. 2026-12-27 16:26 阶段结论：新增候选证伪，轮转从同 JVM 修正为进程级并实测通过

- 三组新阴性对照：回调表 #205 的 112B 令牌替换 76B 得 `X-Neptune -10`；1200 节点图的 soData 三模式（`-Dnosodata`/`-Dstrictsodata`/全量）均 null；两份真机 401408B `soData` 差分仅 24 区 ASLR 指针漂移、无独立密钥块。~104B 缺口仍归因于 guest 无法复现的设备/TEE 会话密钥态，`/api/playlist/tracks` 继续 `available=false`。
- **修复 14:55 遗留的真实缺陷**：`tools/RotationSmokeTest.java` 压测证明「同 JVM 轮转 guest」在达到上限后新建 guest 8/8 自检失败（旧 emulator 无法 `close()`、共存污染 Unicorn2 全局 JIT），会导致服务永久失效。改为进程级轮转：达 `maxSignsPerGuest` 以 `rc=2` 退出、连续失败 8 次以 `rc=3` 退出，由 `tools/run_server_supervised.sh` 拉起干净 JVM；`init-retries` 8→4，新增 `restart-on-rotation` / `consecutiveFailures` 观测。
- 实测：3 轮 × 10 次签名全部有效（Medusa 817–828B），每轮第 10 次干净退出 `rc=2`；`mvn -B test` 6/6 PASS；重启生产服务后 `/api/health` = `unidbg-native-armeabi-v7a`、`signatureValid=true`、`restartOnRotation=true`，5 项 REST PASS，`/api/playlist/tracks` 诚实降级。

## 15. 2026-12-27 16:42 阶段结论：X-Medusa 输出写点倒推闭环，112B 缺口收敛到具体函数与长度寄存器

- 通过 `Hg32Probe -Dwrdump/-Dmedusawatch/-Dwrreg` 首次从输出写点倒推：`X-Medusa` 822B 输出缓冲由 `so+0x29ee80..0x29f308` 区段五段构造；清零（206×4B）→ 写 5 个 TAG 头字与尾部 → 写 2B 随机 + `0x0001` → `so+0x29f290` 以 `r2=0x318 (792)` 从现场堆源缓冲 `r1` 拷入 8B 步进载荷。
- 源缓冲 `0x1346b704` 位于 guest 现场新分配堆（真机 lv 图节点/野页范围之外），有效密文恰为 792B，其后 0x28 全零；真机 933B 对应源缓冲 904B（`r2=0x388`），差 112B = 14×8B。缺口收敛为 `so+0x29ee80..0x29f308` 上游 VM 现场生成源缓冲的长度差异（设备/TEE 会话密钥态），排除输出格式、长度参数截断与图搬运丢失。
- `/api/playlist/tracks` 继续 `available=false`，不伪造直链；游客态 5 项 PASS 与登录态后置不变。

## 16. 2026-12-27 16:55 阶段结论：Medusa 上游词表闭环（198→226 个 4B 词）与 ABI 证伪

- 修正反汇编架构：`so+0x29ee80..0x29f308` 为 ARM 模式 NEON memcpy（磁盘与运行期镜像一致，无运行期解密）；`r2` 每 8 次 8B 写减 0x40，与 792B / 99×8B 吻合。
- 上游链闭环：VM 分发器 `0x122d2ec4` 生成 `0x1346b047` 的 721B 会话 blob → `0x1245f2ec` 按 `r2=0x28e(654)` 拷贝 → `0x122d330c` + `0x1245f308` 组装 `0x1346b704` 的 198×4B 序列化词表 → `0x1245f290` 按 `r2=0x318(792)` 拷入输出；真机 933B 对应 **226×4B 词表（+28 个 4B 词 = +112B）**，上游 blob 相应 833B。
- 证伪 ABI/构建差异：真机 APK 仅含 `lib/armeabi-v7a/libmetasec_ml.so`（3,306,768B），与 unidbg 同二进制，故 112B 确为 guest 会话态差异。
- 真机 904B 源缓冲直接抓取因当前设备 `127.0.0.1:16416` 的 Java 桥不可用（x86_64 frida-server + 32 位 ART）与瞬态缓冲未命中而搁置，需 Java 桥可用设备复抓；`/api/playlist/tracks` 仍 `available=false`，不伪造直链；纯服务端 5 项游客 REST PASS 不变。

## 17. 2026-12-27 17:05 指纹假说排查：112B 零槽定位与注入证伪

- 用户提出 112B 可能是指纹。重建上游 blob `0x1346b047` 得精确布局：714B 高熵密文 + **112B 全零保留槽**（`0x2ca..0x339`，密文末字节 `0x1346b310`，URL `"http"` 于 `0x339`）+ URL；与 +112B / +28×4B 词量级完全吻合。
- 排查状态文件（`.msp_589c...` 119B、`.msf3_42e4...` 124B、`klink_egdi` 42B）、回调表 #205 112B、各 lv 图，均无匹配 112B 指纹实体。
- `Hg32Probe -Dfpinject=<112B>` 在词表序列化前注入 112B 高熵指纹候选：`[FPINJECT] wrote 112B at 0x1346b311`，`X-Medusa` 仍 823B，注入字节未进入最终载荷 ⇒ 否定「仅填 112B 槽即可」，+28 词由独立 VM 会话态字段/计数决定。
- 真机取证修复 Frida 17 `readByteArray` 与 TAG XOR 校验，确认设备 16416 spawn Java 桥崩溃、attach 无 Java 桥、houdini 下无 ARM 模块表；取证进程与 frida-server 已清理。生产服务 `mvn -B test` 6/6 PASS，`/api/health` = `unidbg-native-armeabi-v7a` / `signatureValid=true`，`/api/playlist/tracks` 仍 `available=false`。

## 18. 2026-12-27 17:20 写点寄存器闭环：112B 保留槽系缺失 VM 会话态的并行输出

- `Hg32Probe` 新增 `-Drdsamp=<pc>` / `-Dwraddr=<addr>`（均基于稳定读写 hook，无 CodeHook TB 扰动）。
- 精确修正上游布局：固定 896B (`0x380`) 缓冲中 **787B (`0x313`) 高熵密文 + 109B 全零保留槽**，URL `"http"` 于 `0x380`；序列化词表缓冲分配 **798B (`0x31e`)**、有效 198×4B=792B，由 VM 分发器 `0x122cd40c → 0x122d330c` 逐词生成，最终 `0x1245f290` 拷入 821B 输出。
- 因此 112B 零槽与真机 +28×4B 词都是同一缺失的约 112B 设备/指纹 VM 会话态的输出侧表现；仅填零槽无法改变序列化词数，指纹假说在「输出侧填槽」路径上被证伪，缺口归因（设备原生/TEE 会话态）不变。
- 两份 1200 节点 lv 图均为 128B 页，无 112B 指纹实体；后台遗留取证任务已清理，生产服务纯服务端零依赖，`/api/playlist/tracks` 继续 `available=false`。

## 19. 2026-12-27 17:35 长度因果注入三组阴性对照：+112B 非单一长度字段

- `Hg32Probe` 新增 `-Dlenpatch=<112B>`；在词表缓冲 `0x1346b700+len` 补写 112B 候选（经 `[WR_SRC]` 自证已落入缓冲），分别修补词表 `std::string` 头、VM 序列化器 `0x122d330c` 写栈 `0xe4ffd648` 的 `0x313` 与 `0x31e` 长度字（后者 `mem_read` 自证已改为 0x38f）。
- 三组实验中 `0x1245f290` 的 `r2` 始终 789–792B、`X-Medusa` 始终 822–824B 且候选标记零传播 ⇒ 输出长度由独立 VM 状态对象/计数决定，非单一长度寄存器；+112B 需真实设备/TEE 绑定 112B 指纹态。
- `capture/` 390 份资产与 1200 节点 lv 图均无可用 112B 指纹实体；`/api/playlist/tracks` 继续 `available=false`，不伪造直链。

## 20. 2026-12-27 17:58 工程收敛：Unicorn2 section 累积根因修复与探针精简

- **停止叠加诊断开关**：移除 `Hg32Probe` 中 `-Dfpinject/-Dlenpatch/-Drdsamp/-Dwraddr/-Dwrreg` 一次性注入与寄存器采样代码块，保留 `-Dwrtrack/-Dwrdump` 等核心验证开关；精简后探针编译并实测签名通过，不再新增开关。
- **修复 `exec.c:837 map->sections_nb` 断言的真正根因**：`Metasec32Signer.transplantGraph()` 对 1200 个 lv 节点与 1518 个兜底高地址页逐页 `memory.malloc(0x1000)`，产生约 2718 个 Unicorn2 memory section。改为两块连续分配（节点 4.8MB + 兜底 16MB 空闲区按 0x1000 步长切分），section 数降至 2；同时删除禁止调用的 `Guest.close()` 死代码。修复前压测 18 次签名即触发 native 断言，修复后连续 66 次签名 30/30 健康探针零失败、零重启。
- **修复假状态**：`SessionService.status()` 原硬编码 `signBackend=unidbg-cross-app`、`signReady=false`（读 64 位跨 app 签名器），改读 `Metasec32Signer` 真实状态，与 `/api/health` 口径一致；清理 `HongguoApiClient` 等价双分支。
- 验收：`mvn -B test` 6/6 PASS；`/api/search`（URL 编码中文）/`/api/rank`/`/api/recommend`/`/api/playlist` 均真值通过，`/api/health` = `unidbg-native-armeabi-v7a`、`signatureValid=true`；`/api/playlist/tracks` 继续 `available=false` 诚实降级。

## 21. 2026-12-27 18:05 生产代码缺陷修复与 video_model 穷尽性排查

- **`PlaylistService.tracks()` 两处修复**：缺 `seriesId`/`vids` 时原代码仍向被门控的 `video_model` 打 3 次签名请求，现在提前返回 `ok=false`；对 `available=false` 负结果缓存 120s（有直链 60s），重复调用从 3.44s 降到 0.17s，不重复消耗原生签名配额。
- **`SessionService.update()` 换会话后未清缓存**：注入新画像后业务缓存仍返回旧会话数据，现在 `cache.clear()`。
- **移除 `HongguoApiClient` 无效降级**：32 位原生签名异常时降级到番茄海外 6.8.1.32 跨 app 签名器（旧版 240/48 字符头与红果新版门禁不兼容），只会产生无效请求；现在直接失败交由上层重试，网关只使用红果 7.4.9.32 原生头。
- **`video_model` 离线穷尽性复核（无新增开关）**：
  - 配对现场输入头 14 项与生产 `buildHeaders()` 产出的 14 项完全一致，排除头集差异导致 `X-Medusa` 932B vs 823B 的可能；
  - `lv_vm_graph.json` × `msstate_v1/paired` 与 `lv_vm_paired_graph.json` × `msstate_v1/paired`、`lv_vm_full_graph.json` 全组合（`fullmat_*`）要么 null、要么 820–824B，排除图/store 错配；
  - 离线解析 `.mss`（文本）与 `.msp`（224/244B 加密 bootstrap）均无 112B 高熵指纹实体。
  - 结论：剩余缺口只能在 Java 桥可用的真机设备/TEE 现场取得，生产继续诚实降级，不伪造直链。
- 验收：`mvn -B test` 6/6 PASS；全接口回归通过，`/api/health` = `unidbg-native-armeabi-v7a`、`signatureValid=true`、`consecutiveFailures=0`。

## 22. 2026-12-27 18:15 阶段结论：0x30001 回调精确分派 + video_model 解析器修复

- 修复生产 `Metasec32Signer` 与 `Hg32Probe` 的 `0x30001` 回调折叠：`get_token`(76B)、`haku`(112B)、`report`(56B) 按 URL 精确分派；确认 #205 `haku` 的 112B 风险响应剂量与 `X-Medusa` 缺口吻合，但 guest 签名现场不触发 `0x30001|haku`，以 `0x1c23a0` 主动调用 haku URL 亦 `ret=-1` 且 `X-Medusa` 仍 825B（阴性），不伪造直链。
- 修复 `PlaylistService.tracks()` 对 `video_model` 的解析：兼容真机「JSON 字符串 + `video_list[]` 内 `main_url`/`backup_url`/`encrypt_info.spade_a`」结构，避免网关放行后仍返回 `mainUrl=null`；补 `PlaylistTrackParserTest` 2 项回归。
- 架构文档 `docs/ARCHITECTURE.md` 同步为armeabi-v7a 原生主签名引擎与真实模块/API 说明。
- 验收：`mvn -B test` **8/8 PASS**；看护服务 `/api/health` = `unidbg-native-armeabi-v7a`、`signatureValid=true`；搜索/榜单/推荐/播放详情 5 项真值 PASS，`/api/playlist/tracks` 继续 `available=false` 诚实降级，纯服务端零 MuMu/Frida 运行期依赖。


## 23. 2026-12-27 18:35 方向纠正：104B = SDI token 的 base64 文本，在线获取已闭环（§24 已推翻 104B 归因；在线取 token 实现仍有效）

- 修正 §19/§22「112B haku / TEE 指纹」误判：真机解码 925/927/928B（同会话 933B）、guest 818–825B，实际差 **104B**；`get_token` 76B 响应的 base64 恰为 **104 字符**，对应公开资料中 X-Medusa 明文 protobuf **字段 16「SDI token 文本；空值不编码」**。
- 纯服务端在线 `POST /sdi/get_token` 实测 HTTP 200、每次返回新鲜 76B SDI token；固化 `tools/fetch_sdi_token.py` 与生产 `Metasec32Signer.refreshSdiToken()`，服务日志确认刷新成功。
- `Hg32Probe.callGtNetwork()` 修正 `0x1c23a0` 的 `r1=s0` 参数错位；native 消费链与字段 16 注入点尚未闭环，`X-Medusa` 仍 824B，`/api/playlist/tracks` 继续 `available=false`。
- 验收：`mvn -B test` **8/8 PASS**；看护服务重启后 `/api/health` = `unidbg-native-armeabi-v7a`、`signatureValid=true`、`consecutiveFailures=0`，全接口真值回归通过。

## 24. 2026-12-27 20:10 最终验收：`video_model` 播放直链闭环（真实 `code=0`）

- **方向彻底纠正**：§23「104B = SDI token base64 文本」与更早「112B haku/TEE」均被 `tools/decrypt_medusa_v5.py` 逐字节明文解密推翻；`X-Helios` 经 `tools/verify_helios.py` 证明是 `ts+random` 纯函数，与设备态无关，不是门禁。
- **真实门禁（单变量 A/B 实证）**：在真机已放行请求上仅替换 `X-Medusa` 明文，`f23/f24/f10` 均非必需；服务端强校验 `f5 == URL device_id`，且拒绝 guest 未初始化计数器哨兵 `f15.f2 = 1388734`。`f12 = f17 = 2 × X-Khronos`、`f13 = hashF13(query, body, ts)` 是时间戳自洽字段，guest 原生现场本就正确。
- **生产实现**：`MedusaEnvelopeUpgrader.patchMinimal()` 仅修 `f5` 与 `f15.f2`，`HongguoApiClient.api()` 对 `video_model` 调用；`MedusaMinimalPatchTest` + `MedusaV5FullEnvelopeTest` 断言修正，JUnitCore 5/5 PASS，`mvn -B test` 8/8 PASS。
- **端到端真值**：`GET /api/playlist/tracks?seriesId=7705347789412125721&limit=2` 返回 `ok=true, available=true, count=2`，每集真实 `mainUrl`/`backupUrl`/`spadeA`；搜索/榜单/推荐/播放详情全接口回归通过；`/api/health` = `unidbg-native-armeabi-v7a`、`signatureValid=true`、`consecutiveFailures=0`。
- **合规口径**：无伪造直链、无真机/Frida 运行期依赖；`video_model` 业务请求必须使用 `/api/playlist` 当前有效剧集 ID，过期 ID 会返回上游 `code=101000`。

## 25. 2026-12-27 20:47 最终交付验收：纯算法 V5 生产化 + 登录态按路径携带 + 并发长稳

- **去 unidbg 判据达成**：生产 `signBackend=pure-algorithm-v04.10.03`，`MedusaV5FullEnvelope` 构造 `683B` raw V5 信封（`field21=369`、`v04.10.03` 画像），`PureMetasecV5Signer` 抖动 `_rticket` 命中 `hashF13` mobileV5 branch 12 并同步 `x-ss-req-ticket`/`x-ss-stub`。7.4.9.32 branch 4 控制流扁平化不再作为阻塞项；真实网关 `tools/test_pure_v5_gateway.py` 与 `tools/test_pure_v5_all.py` 均 `code=0`，证明 `X-Argus/X-Gorgon/X-Ladon` 对已测接口非硬门禁。
- **登录态判据**：`LoginService` + `/api/login`、`/api/login/status`、`/api/login/logout` 导入/持久化/过期失效真实 `cookie`/`x-tt-token`；`LoginServiceTest` 断言仅搜索/榜单/推荐附加、播放接口不附加；`config/login.json` 已入 `.gitignore`，附 `config/login.example.json`。自动短信/OAuth 登录未实现（需用户侧完成登录后导入凭据），与用户「登录后这些接口带上即可」的边界一致。
- **回归与压测**：`mvn -B test` 8/8 PASS；JUnitCore 9/9 PASS；`tools/soak_test.py --rounds 10 --workers 8` **70/70 PASS**（15.0s），`tools/soak_test.py --duration 75 --workers 6` **388/388 PASS**（78.9s，4.92 rps，有界在途请求，`signCount` 64→204、`consecutiveFailures=0`）；`/api/health` `signatureValid=true`、`medusaRawBytes=683`、`signBackend=pure-algorithm-v04.10.03`。
- **交付治理**：`docs/ARCHITECTURE.md` 同步纯算法架构与 API 表，历史 unidbg 引擎 `hongguo.sign32.enabled=false` 默认关闭；看护脚本 `tools/run_server_supervised.sh` 具备 9091 端口预检与 `PortInUseException` 不消耗重启额度；`tools/soak_test.py` 固化为可复跑的验收脚本。无伪造数据、无运行期真机/Frida/MuMu 依赖。

## 26. 2026-12-28 14:30–15:00 真机测试：Android 13 真机装 7.4.9.32 + 抓包对拍 + 真机画像回归

- **真机环境**：TrebleDroid vanilla GSI（Android 13 / API 33，arm64-v8a + armeabi-v7a，Magisk root，adb wifi `192.168.13.1:40612`）。红果 7.4.9.32（`com.phoenix.read`，`primaryCpuAbi=armeabi-v7a`）安装成功；冷启动正常，推荐流、搜索建议（`/reading/bookapi/search/suggest/v`）、搜索结果（`/reading/bookapi/search/tab/v`）、播放页均可用（切换视频后首帧出现）。
- **Frida 抓包**：`frida-server-17.5.2-android-arm64` + frida 17.5.2 Python client + `frida-java-bridge 7.1.0` 编译 bundle（Frida 17 已移除内置 Java bridge，脚本需 `import Java from 'frida-java-bridge'` 并 `frida-compile`）。`frida-server 17.16.4` + client 17.27.0 在 32 位进程 spawn 时 `frida-agent-32.so +0x51199e` SIGSEGV（NULL+0x24），换 17.5.2 后稳定。spawn 阶段捕获 `/reading/bookapi/bookmall/tab/v` 完整请求（URL 3618 字符、10 个请求头、6 个安全头）。
- **真机签名对拍**（`X-Khronos=1798439850`）：
  - `X-Argus = base64(le32(X-Khronos))` = `qgMyaw==`（解码 `aa 03 32 6b`）。**修正**：此前 §11/§6.8 记录的 `[K&0xff,(K>>8)&0xff,0x30,0x6b]` 是 MuMu 样本时间戳第 3 字节恰为 `0x30` 的过拟合；`MetasecClassicHeaders.argus74932` 改为 `le32(ts)`（等同 `argusV5`），`MetasecClassicHeadersTest` 断言同步，新增 `sign/RealDeviceOracleTest` 固化对拍。
  - `X-Helios` 48 字符 / 36B，用 `tools/verify_helios.py` 算法 + 明文随机数 `0x3b53c84f` 复算逐字节一致。
  - `X-Gorgon` 52 hex，真机为 `0404…` 开头（新版格式），与公开参考 `Signer.kt` 的 `8404…` 前缀不同；网关不校验，保持现状不伪造。
  - `X-Ladon` 8 字符 / 4B，同 ts 下每请求不同（非 `be32(ts)`）；网关不校验。
  - `X-Medusa` 1260 b64 / 945 raw；`tools/decrypt_medusa_v5.py` 解密：`f5=device_id`、`f12=f17=2×X-Khronos`、`f14=sm3(query)[:6]`（两次抓包 `88db3f08104f` / `c1ae08e45805` 均一致）；`f21=624`（服务端 369）、`f16` deviceToken、`f23/f24` 为更丰富的设备会话态。真机 hashF13 branch 不固定（本样本 branch 3；MuMu 40 条样本覆盖 0..15），服务端是 branch-12 专用 + `_rticket` 抖动命中，故 f13 不对非 12 分支真机样本对拍。
- **真机画像接入**：用抓包的 device query + UA + 请求头构造 `config/session.json`（device_id `3075***4938`、iid `3075***0698`、cdid `b772***ae05`、resolution `1080*2210`、dpi 432、device_type `TrebleDroid vanilla`、os_api 33、os_version 13、`is_x86_device=false`、rom_version `TQ3A.230805.001`），`POST /api/session/update` 生效并登记 `config/devices.json` 为第 2 台 verified 种子（activeId 切换）。
- **验收**：`mvn -B test` **20/20 PASS**（含新增 `RealDeviceOracleTest` 2 项）；`/api/health` ok、`signatureValid=true`、`medusaRawBytes=719`（真机画像）、`consecutiveFailures=0`；`/api/search` code=0 count=2、`/api/rank` 5、`/api/recommend` 5、`/api/playlist` code=0 3 集、`/api/playlist/tracks` `available=true` count=2（真实 `mainUrl`）；`tools/soak_test.py --rounds 6 --workers 6` **42/42 PASS**（11.2s，3.76 rps）。运行期仍零 Frida / 真机依赖（Frida 仅取证）。

## 27. 2026-12-28 15:00–15:50 真机登录态落地：短信登录 + 登录后专属接口

- **真机登录**：红果 7.4.9.32 登录页（`com.dragon.read.component.biz.impl.mine.LoginActivity`）输入手机号 → `security.snssdk.com /passport/mobile/send_code/v1/` 下发验证码 → 输入验证码登录成功：昵称「（昵称已脱敏）」、红果号 `2259****0390`、uid `1246****6640`。`/data/data/com.phoenix.read/shared_prefs/cookieStore.xml` 取 fqnovel.com 域 cookie（sessionid/sid_tt/uid_tt/sid_guard/odin_tt/passport_csrf_token/session_tlb_tag/...），`token_shared_preference.xml` 取 `X-Tt-Token`，`POST /api/login` BYO 导入 → `loggedIn=true`、`config/login.json`（未入库）。
- **passport 出站修正**（反编译 account SDK classes26.dex）：域名 `security.snssdk.com`、路径 `/passport/mobile/send_code/v1/` 与 `/passport/mobile/sms_login/`；表单 `mobile/type/unbind_exist/code` 做 XOR5 十六进制编码（`StringUtils.encryptWithXor`）、`mix_mode=1`、`check_register`、`auto_read`、`captcha`(=mobile_ticket)；passport 请求同样过纯算法 V5 签名（真机 `tryAddRequestFeature` diff=1）。
- **诚实边界**：服务端直发 `/api/login/sms/send` 仍被 passport 网关 `HTTP 403` 空响应拒绝（已签名/未签名、security.snssdk.com/apiHost、带/不带 cookie、明文/XOR mobile 均 403）——passport 还需 SDK 私有公共参数（`com.bytedance.sdk.account.impl.x.c()` 未反编译出）；未伪造。当前主链路是「真机完成短信登录 → `/api/login` 导入凭据」，已实测通过。
- **登录态附加路径**（`LoginService.LOGIN_PREFIXES`，`LoginServiceTest` 断言）：`/reading/bookapi/search/`、`/reading/bookapi/bookmall/`、`/reading/bookapi/read_history/`、`/reading/bookapi/bookshelf/`、`/reading/user/`、`/reading/ugc/person/`、`/novel/commentapi/user/`；播放 `/novel/player/*` 保持游客态。
- **登录后专属接口（新增，游客调用 400）**：`GET /api/me`（`/reading/user/info/v`，`uid=req_id` 必须等于登录 uid → `uidMatches=true`，昵称/红果号/头像）、`GET /api/bookshelf`（`/reading/bookapi/bookshelf/video/list/v`，真机点「收藏成功」后 `count=1`，`series_id=7718122896798796825`）、`GET /api/subscribe`（`/reading/user/subscribe/list/v0/`）、`GET /api/history`（`/reading/bookapi/read_history/list/v`）、`GET /api/wallet`（`/reading/user/wallet/account/info/v`）。
- **游客/登录对照**（同一 `/reading/user/info/v`）：游客 `req_id=374954124252313`、`has_set_avatar=false`、`has_set_username=false`；登录后 `req_id=1246****6640`、`has_set_avatar=true`、`has_set_username=true`、`active_days_7d=7` → 以 `req_id == 登录 uid` 作为登录态生效判据（避免游客假数据冒充）。
- **验收**：`mvn -B -o test` **24/24 PASS**（新增 `LoginGatewayTest` 2 项，登录凭据缺失时 Assumptions 跳过；`LoginServiceTest` 5 项含 XOR5 向量与游客拒绝登录专属接口）；真实网关 `/api/me`、`/api/bookshelf`、`/api/subscribe`、`/api/history`、`/api/wallet` 与 `/api/search`、`/api/rank`、`/api/recommend`、`/api/playlist`、`/api/playlist/tracks`（`available=true` count=2）全 `code=0`；`tools/soak_test.py --rounds 6 --workers 6` **42/42 PASS**（login=True）；`/api/health` `signatureValid=true`、`medusaRawBytes=719`（真机画像）、`consecutiveFailures=0`。
- **设备池纠正**：调试期 guest 探针让 registry 自注册了 `gen-374954124252313` 并覆盖 `config/session.json`；已 `POST /api/device/select?id=seed-3075759765534938` + `DELETE /api/device/gen-374954124252313` + `POST /api/session/update` 恢复真机画像（deviceId 3075***4938、medusaRawBytes 719）。


## 28. 2026-12-28 16:00 修复 passport 403：纯服务端发送短信验证码成功（188****3560 实测）

- **根因（反编译 account SDK `com.bytedance.sdk.account.impl.x.c()` POST 分支）**：
  - URL = 基础 URL + `?passport-sdk-version=5051455`（`x.d(url)` 的 `kk1.h`），**不是**把设备 query 拼在 URL 上；
  - POST body = 业务表单（`mobile/type/unbind_exist/mix_mode/check_register/auto_read`）+ `account_sdk_source=app` + `passport_support_flow=` + `NetworkParams.putCommonParams(map, true)` 的设备公共参数（aid/app_name/version_code/version_name/manifest_version_code/update_version_code/device_platform/os/os_api/os_version/device_type/device_brand/channel/language/resolution/dpi/device_id/iid/cdid/ssmix/ac/host_abi/... 取 `profile.getBaseQuery()` 34 项，剔除 `_rticket`）；
  - 此前的写法（设备 query 放 URL、body 只有手机号）被 passport 网关 `HTTP 403` 空响应拒绝。
  - 响应为 gzip，需要按 `Content-Encoding` 解压后再解析 JSON。
- **参数语义（探测实测）**：`type=1` + `check_register=0` 才是「短信验证码登录」；`check_register=1` 会走「换绑手机号」分支返回 1001「此手机号已绑定到用户「爱吃黄金翡翠的不孝女」上…」；`type=0` → 1204；`type=2/4/5/6` → 3052。
- **实测**：`POST /api/login/sms/send {"mobile":"188****3560"}` → `ok=true, code=0, mobileTicketReady=true`（网关 `data.log_id/mobile="/188******60"/mobile_ticket/retry_time=60`，`message=success`）；`POST /api/login/sms/verify` 用错码 → `code=1203 错误次数过多或验证码过期`（证明 `/passport/mobile/sms_login/` 契约通过，同样不再 403）。
- **改动**：`LoginService.sendSmsCode` 的 `check_register` 1→0；`postPassport` 改为 URL 只带 `passport-sdk-version=5051455&_rticket=<ms>`、body 带业务表单+公共参数+`account_sdk_source`，并补 gzip 响应解压与 4xx 响应头日志。

## 29. 2026-12-28 17:00 网页端收尾验证与开源文档整理

- **网页端**（`src/main/resources/static`，原生 HTML/CSS/JS）：`#/home` 推荐（排序/题材/加载更多）、`#/rank` 榜单、`#/search` 搜索（相关搜索词）、`#/drama/<seriesId>` 剧集详情 + 选集 + 在线播放、`#/login` 短信登录、`#/me` 个人中心（收藏/追更/历史 + 钱包）。`/api/video/stream` 实测返回 `206 video/mp4`（`Content-Range: bytes 0-2047/2733004`，Range 透传可拖动）。
- **无头浏览器验证**（Chrome `--headless=new`，1280×960）：首页 6 卡片 + 已登录用户信息、榜单 6 行、搜索「双面」3 结果 + 相关搜索词、详情页 156 集 + 「已登录：…」提示、我的页（红果号/UID/金币/收藏 1 项）。修正：登录页显示 `当前账号：<昵称>`（此前刷新时序导致显示「当前账号」占位）。
- **文档规范化**：新增 `README.md`、`LICENSE`（GPL-3.0）、`CONTRIBUTING.md`、`SECURITY.md`、`CHANGELOG.md`、`CITATION.cff`、`.editorconfig`、`docs/assets/screenshots/`；新增学术论文 `docs/research/ACADEMIC_PAPER.md`；移除三份文档末尾的无关生成标记；`.gitignore` 增补 `.loomy-browser-downloads/`、`.workbuddy/`、`.idea/`。
- **清理**：`logs/` 由 431MB 清理为仅保留 `server_supervised.log`、`supervisor.out` 与真机对拍夹具 `real_device_medusa.json`（测试用，不入库）；移除 Frida 客户端/脚本、jadx 反编译产物、设备截图、真实 cookie 文件、`_webcheck` 临时目录；移除 `research/medusa-v5-ref/tree.json`（未被引用）并补 `README.md` 说明其 GPL-3.0 来源。
