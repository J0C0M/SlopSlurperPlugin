package com.slopslurper.plugin.web;

import com.slopslurper.plugin.web.ResponseCache.Response;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ResponseCacheTest {

    private final AtomicLong now = new AtomicLong(1000);
    private final AtomicInteger computed = new AtomicInteger();
    private final ResponseCache cache = new ResponseCache(100, 10, now::get);

    private Callable<Response> answer(int status, int size) {
        return () -> {
            computed.incrementAndGet();
            return new Response(status, new byte[size]);
        };
    }

    @Test
    void zelfdeVraagWordtBewaardTotHijVerloopt() throws Exception {
        cache.get("a", answer(200, 1));
        now.addAndGet(99);
        cache.get("a", answer(200, 1));
        assertEquals(1, computed.get());
        cache.get("b", answer(200, 1));
        assertEquals(2, computed.get());
        now.addAndGet(1);
        cache.get("a", answer(200, 1));
        assertEquals(3, computed.get());
    }

    @Test
    void gelijktijdigeVragenDelenEenBerekening() throws Exception {
        CountDownLatch started = new CountDownLatch(1), release = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(5);
        try {
            List<Future<Response>> all = new ArrayList<>();
            all.add(pool.submit(() -> cache.get("a", () -> {
                computed.incrementAndGet();
                started.countDown();
                release.await();
                return new Response(200, new byte[1]);
            })));
            started.await();
            now.addAndGet(1000); // duurt langer dan de bewaartijd: nog steeds aansluiten
            for (int i = 0; i < 4; i++) {
                all.add(pool.submit(() -> cache.get("a", answer(200, 1))));
            }
            Thread.sleep(100); // de anderen de kans geven om aan te sluiten
            release.countDown();
            for (Future<Response> f : all) {
                assertEquals(200, f.get().status());
            }
        } finally {
            pool.shutdownNow();
        }
        assertEquals(1, computed.get());
    }

    @Test
    void foutenWordenNietBewaard() throws Exception {
        assertThrows(IOException.class, () -> cache.get("a", () -> {
            throw new IOException("stuk");
        }));
        assertEquals(404, cache.get("a", answer(404, 1)).status());
        assertEquals(200, cache.get("a", answer(200, 1)).status());
        assertEquals(2, computed.get());
    }

    @Test
    void geheugenBlijftBeperkt() throws Exception {
        cache.get("a", answer(200, 8));
        cache.get("b", answer(200, 8)); // past er niet meer bij
        cache.get("b", answer(200, 8));
        assertEquals(3, computed.get());
        now.addAndGet(100); // a verloopt, dus nu wel
        cache.get("b", answer(200, 8));
        cache.get("b", answer(200, 8));
        assertEquals(4, computed.get());
    }
}
