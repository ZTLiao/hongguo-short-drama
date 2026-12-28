package com.hongguo.drama.config;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.annotation.PostConstruct;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 设备画像自注册与轮换池：自主生成同源的红果 7.4.9.32 设备身份（device_id/iid/cdid/klink_egdi），
 * 按使用次数/失败次数/时长自动轮换，并原子激活到 {@link DeviceProfileService}。
 *
 * <p>仅用于自有设备画像的本地模拟与轮换，不绕过官方风控或批量伪造账号。
 */
@Service
public class DeviceProfileRegistry {

    private static final Logger log = LoggerFactory.getLogger(DeviceProfileRegistry.class);

    private static final String DEVICE_MODEL = "22041211A";
    private static final String DEVICE_BRAND = "Redmi";
    private static final String ROM_VERSION = "V417IR release-keys";
    private static final String UA = "com.phoenix.read/74932 (Linux; U; Android 12; zh_CN; "
            + DEVICE_MODEL + "; Build/V417IR;tt-ok/3.12.13.20)";

    private final DeviceProfileService profile;
    private final SecureRandom random = new SecureRandom();

    @Value("${hongguo.device.pool-file:config/devices.json}")
    private String poolFile;
    @Value("${hongguo.device.max-use-per-device:200}")
    private int maxUsePerDevice;
    @Value("${hongguo.device.max-failures-per-device:3}")
    private int maxFailuresPerDevice;
    @Value("${hongguo.device.auto-register:true}")
    private boolean autoRegister;

    private final Object lock = new Object();
    private JSONObject pool = new JSONObject(true);

    public DeviceProfileRegistry(DeviceProfileService profile) {
        this.profile = profile;
    }

    @PostConstruct
    public void init() {
        synchronized (lock) {
            // 依赖 Bean 的 @PostConstruct 顺序不保证，必要时主动初始化一次当前会话
            if (profile.raw().getJSONObject("baseQuery") == null
                    || profile.raw().getJSONObject("baseQuery").getString("device_id") == null) {
                profile.init();
            }
            File file = new File(poolFile);
            if (file.exists()) {
                try {
                    pool = JSON.parseObject(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8));
                    if (pool == null) {
                        pool = new JSONObject(true);
                    }
                } catch (Exception e) {
                    log.warn("加载设备池失败，重建: {}", e.getMessage());
                    pool = new JSONObject(true);
                }
            } else {
                pool = new JSONObject(true);
            }
            if (pool.getJSONArray("devices") == null) {
                pool.put("devices", new com.alibaba.fastjson.JSONArray());
            }
            if (pool.getJSONArray("devices") == null || pool.getJSONArray("devices").isEmpty()) {
                seedFromActiveProfile();
            }
            activateActive();
        }
    }

    /** 把已存在的 config/session.json 作为 1 号种子设备登记入池，避免首启即变更线上身份。 */
    private void seedFromActiveProfile() {
        JSONObject q = profile.raw().getJSONObject("baseQuery");
        if (q == null || q.getString("device_id") == null) {
            return;
        }
        JSONObject entry = new JSONObject(true);
        entry.put("id", "seed-" + q.getString("device_id"));
        entry.put("source", "captured");
        entry.put("verified", true);
        entry.put("deviceId", q.getString("device_id"));
        entry.put("iid", q.getString("iid"));
        entry.put("cdid", q.getString("cdid"));
        entry.put("klinkEgdi", q.getString("klink_egdi"));
        entry.put("createdAt", System.currentTimeMillis());
        entry.put("useCount", 0);
        entry.put("failures", 0);
        entry.put("lastUsedAt", 0L);
        pool.getJSONArray("devices").add(entry);
        pool.put("activeId", entry.getString("id"));
        save();
        log.info("设备池已登记种子画像 deviceId={}", mask(entry.getString("deviceId")));
    }

    private void activateActive() {
        String activeId = pool.getString("activeId");
        JSONObject entry = findEntry(activeId);
        if (entry == null && !pool.getJSONArray("devices").isEmpty()) {
            entry = pool.getJSONArray("devices").getJSONObject(0);
            activeId = entry.getString("id");
            pool.put("activeId", activeId);
        }
        if (entry != null && "generated".equals(entry.getString("source"))) {
            applyToProfile(entry);
        }
    }

    /** 新注册一个自生成设备画像并激活。 */
    public synchronized Map<String, Object> register(int count) {
        int n = Math.max(1, Math.min(10, count));
        JSONObject last = null;
        for (int i = 0; i < n; i++) {
            last = generateEntry();
            pool.getJSONArray("devices").add(last);
        }
        if (last != null) {
            activate(last.getString("id"));
        }
        save();
        return status();
    }

    /** 手动激活指定设备。 */
    public synchronized Map<String, Object> activate(String id) {
        JSONObject entry = findEntry(id);
        if (entry == null) {
            throw new IllegalArgumentException("设备不存在: " + id);
        }
        applyToProfile(entry);
        pool.put("activeId", id);
        entry.put("failures", 0);
        save();
        log.info("已激活设备 id={} deviceId={}", id, mask(entry.getString("deviceId")));
        return status();
    }

    /** 轮换到下一个健康设备；必要时（仅 1 台且 auto-register）自动注册一台新设备。 */
    public synchronized Map<String, Object> rotate(String reason) {
        com.alibaba.fastjson.JSONArray devices = pool.getJSONArray("devices");
        if (devices == null || devices.isEmpty()) {
            return register(1);
        }
        int idx = indexOf(pool.getString("activeId"));
        int size = devices.size();
        if (size == 1) {
            if (!autoRegister) {
                log.info("设备池仅 1 台且自动注册关闭，跳过轮换 reason={}", reason);
                return status();
            }
            return register(1);
        }
        for (int step = 1; step <= size; step++) {
            JSONObject cand = devices.getJSONObject((idx + step) % size);
            if (cand.getIntValue("failures") < maxFailuresPerDevice
                    && cand.getBooleanValue("verified")) {
                return activate(cand.getString("id"));
            }
        }
        // 无其他已验证设备：若开启自动注册则生成新候选，否则保持在已验证设备
        if (autoRegister) {
            return register(1);
        }
        log.info("设备池中无其他已验证设备，保持当前设备 reason={}", reason);
        return status();
    }

    /** 每次请求前由网关调用：达到轮换阈值时自动切换。 */
    public void rotateIfNeeded() {
        synchronized (lock) {
            JSONObject active = findEntry(pool.getString("activeId"));
            if (active == null) {
                return;
            }
            boolean exhausted = active.getIntValue("useCount") >= maxUsePerDevice
                    || active.getIntValue("failures") >= maxFailuresPerDevice;
            if (exhausted) {
                rotate("threshold");
            }
        }
    }

    public void recordSuccess() {
        synchronized (lock) {
            JSONObject active = findEntry(pool.getString("activeId"));
            if (active != null) {
                active.put("useCount", active.getIntValue("useCount") + 1);
                active.put("failures", 0);
                active.put("lastUsedAt", System.currentTimeMillis());
                save();
            }
        }
    }

    public void recordFailure() {
        synchronized (lock) {
            JSONObject active = findEntry(pool.getString("activeId"));
            if (active != null) {
                active.put("failures", active.getIntValue("failures") + 1);
                save();
            }
        }
    }

    /** 标记设备是否通过播放直链验证（经 BYO 服务端注册的画像可标记为 verified）。 */
    public synchronized Map<String, Object> setVerified(String id, boolean verified) {
        JSONObject entry = findEntry(id);
        if (entry == null) {
            throw new IllegalArgumentException("设备不存在: " + id);
        }
        entry.put("verified", verified);
        save();
        return status();
    }

    public synchronized Map<String, Object> remove(String id) {
        com.alibaba.fastjson.JSONArray devices = pool.getJSONArray("devices");
        int idx = indexOf(id);
        if (idx < 0) {
            throw new IllegalArgumentException("设备不存在: " + id);
        }
        if (devices.size() <= 1) {
            throw new IllegalArgumentException("不能删除最后一台设备");
        }
        devices.remove(idx);
        if (id.equals(pool.getString("activeId"))) {
            activate(devices.getJSONObject(0).getString("id"));
        }
        save();
        return status();
    }

    public synchronized Map<String, Object> status() {
        com.alibaba.fastjson.JSONArray devices = pool.getJSONArray("devices");
        List<Map<String, Object>> list = new ArrayList<>();
        if (devices != null) {
            for (int i = 0; i < devices.size(); i++) {
                JSONObject e = devices.getJSONObject(i);
                Map<String, Object> m = new LinkedHashMap<>();
                m.put("id", e.getString("id"));
                m.put("source", e.getString("source"));
                m.put("deviceId", mask(e.getString("deviceId")));
                m.put("iid", mask(e.getString("iid")));
                m.put("cdid", mask(e.getString("cdid")));
                m.put("active", e.getString("id").equals(pool.getString("activeId")));
                m.put("verified", e.getBooleanValue("verified"));
                m.put("useCount", e.getIntValue("useCount"));
                m.put("failures", e.getIntValue("failures"));
                m.put("createdAt", e.getLongValue("createdAt"));
                list.add(m);
            }
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("poolFile", poolFile);
        out.put("activeId", pool.getString("activeId"));
        out.put("deviceCount", list.size());
        out.put("devices", list);
        out.put("policy", policy());
        return out;
    }

    private Map<String, Object> policy() {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("maxUsePerDevice", maxUsePerDevice);
        p.put("maxFailuresPerDevice", maxFailuresPerDevice);
        p.put("autoRegister", autoRegister);
        return p;
    }

    private JSONObject generateEntry() {
        String deviceId = randomDigits(15);
        String iid = randomDigits(15);
        String cdid = UUID.randomUUID().toString();
        byte[] egdi = new byte[32];
        random.nextBytes(egdi);
        String klinkEgdi = Base64.getUrlEncoder().withoutPadding().encodeToString(egdi);
        String id = "gen-" + deviceId;

        JSONObject q = new JSONObject(true);
        q.put("manifest_version_code", "74932");
        q.put("is_64_runtime", "false");
        q.put("is_64_device", "true");
        q.put("iid", iid);
        q.put("channel", "update");
        q.put("device_type", DEVICE_MODEL);
        q.put("language", "zh");
        q.put("host_abi", "armeabi-v7a");
        q.put("dragon_device_type", "phone");
        q.put("resolution", "1280*720");
        q.put("update_version_code", "74932");
        q.put("cdid", cdid);
        q.put("pv_player", "74932");
        q.put("os_api", "32");
        q.put("klink_egdi", klinkEgdi);
        q.put("dpi", "240");
        q.put("is_x86_device", "false");
        q.put("compliance_status", "0");
        q.put("ac", "wifi");
        q.put("os", "android");
        q.put("device_id", deviceId);
        q.put("os_version", "12");
        q.put("version_code", "74932");
        q.put("app_name", "novelread");
        q.put("version_name", "7.4.9.32");
        q.put("device_brand", DEVICE_BRAND);
        q.put("need_personal_recommend", "1");
        q.put("ssmix", "a");
        q.put("player_so_load", "1");
        q.put("device_platform", "android");
        q.put("is_android_pad_screen", "1");
        q.put("aid", "8662");
        q.put("rom_version", ROM_VERSION);

        String raw = "device_platform=android&os=android&ssmix=a&_rticket=" + System.currentTimeMillis()
                + "&cdid=" + cdid
                + "&channel=update&aid=8662&app_name=novelread&version_code=74932&version_name=7.4.9.32"
                + "&manifest_version_code=74932&update_version_code=74932&resolution=1280*720&dpi=240"
                + "&device_type=" + DEVICE_MODEL + "&device_brand=" + DEVICE_BRAND
                + "&language=zh&os_api=32&os_version=12&ac=wifi&is_64_runtime=false&is_64_device=true"
                + "&&host_abi=armeabi-v7a&dragon_device_type=phone&pv_player=74932&is_x86_device=false"
                + "&compliance_status=0&need_personal_recommend=1&player_so_load=1"
                + "&is_android_pad_screen=1&rom_version=V417IR+release-keys"
                + "&iid=" + iid + "&device_id=" + deviceId + "&klink_egdi=" + klinkEgdi;

        JSONObject headers = new JSONObject(true);
        headers.put("x-xs-from-web", "0");
        headers.put("x-vc-bdturing-sdk-version", "4.0.3.cn");
        headers.put("cookie", "");
        headers.put("sdk-version", "2");
        headers.put("x-tt-store-region-src", "did");
        headers.put("x-tt-store-region", "cn-gd");
        headers.put("lc", "101");
        headers.put("accept-encoding", "gzip");
        headers.put("accept", "application/json; charset=utf-8,application/x-protobuf");
        headers.put("passport-sdk-version", "5051455");
        headers.put("user-agent", UA);

        JSONObject entry = new JSONObject(true);
        entry.put("id", id);
        entry.put("source", "generated");
        entry.put("verified", false);
        entry.put("deviceId", deviceId);
        entry.put("iid", iid);
        entry.put("cdid", cdid);
        entry.put("klinkEgdi", klinkEgdi);
        entry.put("createdAt", System.currentTimeMillis());
        entry.put("useCount", 0);
        entry.put("failures", 0);
        entry.put("lastUsedAt", 0L);
        entry.put("baseQuery", q);
        entry.put("baseQueryRaw", raw);
        entry.put("sessionHeaders", headers);
        return entry;
    }

    private void applyToProfile(JSONObject entry) {
        JSONObject q = entry.getJSONObject("baseQuery");
        JSONObject h = entry.getJSONObject("sessionHeaders");
        String raw = entry.getString("baseQueryRaw");
        if (q == null || h == null || raw == null) {
            // 种子设备直接使用 session.json 中的完整画像
            return;
        }
        Map<String, String> qm = new LinkedHashMap<>();
        for (String k : q.keySet()) {
            qm.put(k, String.valueOf(q.get(k)));
        }
        Map<String, String> hm = new LinkedHashMap<>();
        for (String k : h.keySet()) {
            hm.put(k, String.valueOf(h.get(k)));
        }
        profile.update(qm, hm, profile.getApiHost(), raw);
    }

    private JSONObject findEntry(String id) {
        if (id == null) {
            return null;
        }
        com.alibaba.fastjson.JSONArray devices = pool.getJSONArray("devices");
        if (devices == null) {
            return null;
        }
        for (int i = 0; i < devices.size(); i++) {
            JSONObject e = devices.getJSONObject(i);
            if (id.equals(e.getString("id"))) {
                return e;
            }
        }
        return null;
    }

    private int indexOf(String id) {
        com.alibaba.fastjson.JSONArray devices = pool.getJSONArray("devices");
        if (devices == null || id == null) {
            return -1;
        }
        for (int i = 0; i < devices.size(); i++) {
            if (id.equals(devices.getJSONObject(i).getString("id"))) {
                return i;
            }
        }
        return -1;
    }

    private String randomDigits(int len) {
        StringBuilder sb = new StringBuilder(len);
        sb.append(1 + random.nextInt(9));
        for (int i = 1; i < len; i++) {
            sb.append(random.nextInt(10));
        }
        return sb.toString();
    }

    private static String mask(String v) {
        if (v == null || v.isEmpty()) {
            return "(none)";
        }
        if (v.length() <= 8) {
            return v.substring(0, 2) + "***";
        }
        return v.substring(0, 4) + "***" + v.substring(v.length() - 4);
    }

    private void save() {
        try {
            File target = new File(poolFile);
            File parent = target.getAbsoluteFile().getParentFile();
            if (parent != null && !parent.exists()) {
                parent.mkdirs();
            }
            File tmp = new File(target.getAbsolutePath() + ".tmp");
            Files.write(tmp.toPath(), pool.toJSONString().getBytes(StandardCharsets.UTF_8));
            Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (Exception e) {
            throw new IllegalStateException("保存设备池失败: " + e.getMessage(), e);
        }
    }
}
