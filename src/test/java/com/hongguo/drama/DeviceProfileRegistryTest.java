package com.hongguo.drama;

import com.hongguo.drama.config.DeviceProfileRegistry;
import com.hongguo.drama.config.DeviceProfileService;
import org.junit.Test;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;

/** 设备画像自注册与轮换回归（使用临时文件，不触碰真实 config/session.json）。 */
public class DeviceProfileRegistryTest {

    @Test
    public void registerGeneratesDistinctIdentitiesAndRotates() throws Exception {
        Path sessionFile = Files.createTempFile("hg-session-", ".json");
        Path poolFile = Files.createTempFile("hg-pool-", ".json");
        try {
            Files.write(sessionFile, "{}".getBytes(StandardCharsets.UTF_8));
            Files.write(poolFile, "{}".getBytes(StandardCharsets.UTF_8));

            DeviceProfileService profile = new DeviceProfileService();
            set(profile, "sessionFile", sessionFile.toString());
            set(profile, "defaultApiHost", "api5-normal-sinfonlinea.fqnovel.com");
            profile.init();

            DeviceProfileRegistry registry = new DeviceProfileRegistry(profile);
            set(registry, "poolFile", poolFile.toString());
            set(registry, "maxUsePerDevice", 200);
            set(registry, "maxFailuresPerDevice", 3);
            set(registry, "autoRegister", true);
            registry.init();

            Map<String, Object> s0 = registry.status();
            assertEquals(0, s0.get("deviceCount")); // 空画像无种子

            Map<String, Object> s1 = registry.register(1);
            assertEquals(1, s1.get("deviceCount"));
            String key1 = profile.getIdentityKey();
            assertTrue("baseQueryRaw 应包含生成的 device_id",
                    profile.getBaseQueryRaw().contains(profile.getBaseQuery().get("device_id")));
            assertNotEquals("(none)", profile.getBaseQuery().get("device_id"));

            Map<String, Object> s2 = registry.register(1);
            assertEquals(2, s2.get("deviceCount"));
            assertNotEquals("轮换后身份必须变化", key1, profile.getIdentityKey());
            assertNotEquals(s1.get("activeId"), s2.get("activeId"));

            String active2 = (String) s2.get("activeId");
            for (Object item : (List<?>) s2.get("devices")) {
                registry.setVerified((String) ((Map<?, ?>) item).get("id"), true);
            }
            Map<String, Object> s3 = registry.rotate("unit-test");
            assertEquals(2, s3.get("deviceCount"));
            assertNotEquals(active2, s3.get("activeId"));

            // 从池文件重新加载，验证持久化
            DeviceProfileRegistry reloaded = new DeviceProfileRegistry(profile);
            set(reloaded, "poolFile", poolFile.toString());
            set(reloaded, "maxUsePerDevice", 200);
            set(reloaded, "maxFailuresPerDevice", 3);
            set(reloaded, "autoRegister", true);
            reloaded.init();
            assertEquals(2, reloaded.status().get("deviceCount"));
        } finally {
            Files.deleteIfExists(sessionFile);
            Files.deleteIfExists(poolFile);
        }
    }

    private static void set(Object target, String field, Object value) throws Exception {
        Field f = target.getClass().getDeclaredField(field);
        f.setAccessible(true);
        f.set(target, value);
    }
}
