package com.hongguo.drama.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.concurrent.ThreadLocalRandom;

/** 令牌间隔节流（带随机抖动），避免高频请求触发红果风控。 */
@Component
public class RateLimiter {

    @Value("${hongguo.min-request-interval-ms:350}")
    private long minIntervalMs;

    private long lastAcquire;

    public synchronized void acquire() {
        long now = System.currentTimeMillis();
        long jitter = minIntervalMs > 0 ? ThreadLocalRandom.current().nextLong(0, Math.max(1, minIntervalMs / 3)) : 0;
        long wait = (lastAcquire + minIntervalMs + jitter) - now;
        if (wait > 0) {
            try {
                Thread.sleep(wait);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        lastAcquire = System.currentTimeMillis();
    }
}
