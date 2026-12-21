package com.slopslurper.plugin.web;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.function.LongSupplier;

/**
 * Bewaart API-antwoorden een paar seconden, zodat meerdere kijkers één query delen. Vragen er
 * meer tegelijk om hetzelfde, dan rekent alleen de eerste en wachten de anderen daarop.
 *
 * Alleen geslaagde antwoorden (status 200) blijven bewaard; na een fout begint de volgende opnieuw.
 */
final class ResponseCache {

    record Response(int status, byte[] body) {
    }

    private static final class Entry {
        final FutureTask<Response> task;
        final long expires;
        int bytes; // 0 zolang er nog gerekend wordt

        Entry(FutureTask<Response> task, long expires) {
            this.task = task;
            this.expires = expires;
        }
    }

    private final long ttlMs;
    private final long maxBytes;
    private final LongSupplier clock;
    private final Map<String, Entry> entries = new HashMap<>(); // alleen binnen synchronized
    private long bytes;

    /** @param maxBytes meer bewaren we niet; wat er niet bij past, wordt gewoon elke keer berekend */
    ResponseCache(long ttlMs, long maxBytes, LongSupplier clock) {
        this.ttlMs = ttlMs;
        this.maxBytes = maxBytes;
        this.clock = clock;
    }

    Response get(String key, Callable<Response> compute) throws Exception {
        Entry entry;
        boolean first = false;
        synchronized (this) {
            removeExpired();
            entry = entries.get(key);
            if (entry == null) {
                // De tijd loopt vanaf de start: een kijker die elke 10 s ververst, krijgt dan steeds nieuwe data
                entry = new Entry(new FutureTask<>(compute), clock.getAsLong() + ttlMs);
                entries.put(key, entry);
                first = true;
            }
        }
        if (first) {
            entry.task.run();
            finished(key, entry);
        }
        try {
            return entry.task.get();
        } catch (ExecutionException e) {
            throw e.getCause() instanceof Exception cause ? cause : e;
        }
    }

    private synchronized void finished(String key, Entry entry) {
        Response response = null;
        try {
            response = entry.task.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException e) {
            // niet bewaren; get() geeft de fout door
        }
        if (response == null || response.status() != 200 || bytes + response.body().length > maxBytes) {
            entries.remove(key, entry);
            return;
        }
        entry.bytes = response.body().length;
        bytes += entry.bytes;
    }

    private void removeExpired() {
        long now = clock.getAsLong();
        entries.values().removeIf(entry -> {
            if (!entry.task.isDone() || entry.bytes == 0 || now < entry.expires) {
                return false; // wie nog rekent, blijft staan zodat anderen kunnen aansluiten
            }
            bytes -= entry.bytes;
            return true;
        });
    }
}
