package com.hongguo.drama.controller;

import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONObject;
import com.hongguo.drama.config.DeviceProfileRegistry;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** 设备画像自注册与轮换池 REST 入口。 */
@RestController
@RequestMapping("/api/device")
public class DeviceController {

    private final DeviceProfileRegistry registry;

    public DeviceController(DeviceProfileRegistry registry) {
        this.registry = registry;
    }

    @GetMapping("/status")
    public Map<String, Object> status() {
        return registry.status();
    }

    @PostMapping("/register")
    public Map<String, Object> register(@RequestBody(required = false) String body) {
        int count = 1;
        if (body != null && !body.trim().isEmpty()) {
            JSONObject req = JSON.parseObject(body);
            if (req != null && req.getInteger("count") != null) {
                count = req.getInteger("count");
            }
        }
        return registry.register(count);
    }

    @PostMapping("/rotate")
    public Map<String, Object> rotate(@RequestParam(required = false) String reason) {
        return registry.rotate(reason == null ? "manual" : reason);
    }

    @PostMapping("/select")
    public Map<String, Object> select(@RequestParam String id) {
        return registry.activate(id);
    }

    @PostMapping("/verify")
    public Map<String, Object> verify(@RequestParam String id,
                                      @RequestParam(defaultValue = "true") boolean verified) {
        return registry.setVerified(id, verified);
    }

    @DeleteMapping("/{id}")
    public Map<String, Object> remove(@PathVariable String id) {
        return registry.remove(id);
    }
}
