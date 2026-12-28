package com.hongguo.drama;

import com.hongguo.drama.config.DeviceProfileService;
import org.junit.Test;

import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;

import static org.junit.Assert.*;

/** 设备画像 BYO 原子落盘回归（含 baseQueryRaw，不触碰真实 config/session.json）。 */
public class DeviceProfileServiceTest {

    @Test
    public void updatePersistsBaseQueryRawAtomically() throws Exception {
        Path tmp = Files.createTempFile("hongguo-profile-", ".json");
        try {
            Files.write(tmp, "{}".getBytes(StandardCharsets.UTF_8));
            DeviceProfileService p = new DeviceProfileService();
            set(p, "sessionFile", tmp.toString());
            set(p, "defaultApiHost", "api5-normal-sinfonlinea.fqnovel.com");
            p.init();

            p.update(Collections.singletonMap("device_id", "1234567890"),
                    Collections.singletonMap("user-agent", "TestAgent"),
                    "api.example.test", "aid=8662&_rticket=1000");

            assertEquals("api.example.test", p.getApiHost());
            assertEquals("1234567890", p.getBaseQuery().get("device_id"));
            assertEquals("TestAgent", p.getSessionHeaders().get("user-agent"));
            assertEquals("aid=8662&_rticket=1000", p.getBaseQueryRaw());

            // 从磁盘重新加载，验证原子落盘确实包含 baseQueryRaw
            DeviceProfileService reloaded = new DeviceProfileService();
            set(reloaded, "sessionFile", tmp.toString());
            set(reloaded, "defaultApiHost", "default.test");
            reloaded.init();
            assertEquals("aid=8662&_rticket=1000", reloaded.getBaseQueryRaw());
            assertEquals("1234567890", reloaded.getBaseQuery().get("device_id"));
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    private static void set(Object target, String field, Object value) throws Exception {
        Field f = DeviceProfileService.class.getDeclaredField(field);
        f.setAccessible(true);
        f.set(target, value);
    }
}
