package me.mrvoidx.onlyflags.flag;

import java.io.FileNotFoundException;
import java.net.http.HttpClient;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;
import me.mrvoidx.onlyflags.country.Countries;
import me.mrvoidx.onlyflags.net.MineSkinClient;

public final class TextureQueue {

    private static final long MIN_GAP_MS = 3_000;
    private static final long RETRY_BACKOFF_MS = 30_000;
    private static final int MAX_ATTEMPTS = 3;
    private static final long RETRY_FAILED_AFTER_MS = TimeUnit.MINUTES.toMillis(30);
    private static final long PERMANENT = Long.MAX_VALUE;

    public record Failure(String code, boolean permanent) {
    }

    private final TextureCache cache;
    private final HttpClient http;
    private final ScheduledExecutorService executor;
    private final Logger log;
    private final Deque<String> queue = new ConcurrentLinkedDeque<>();
    private final Set<String> pending = ConcurrentHashMap.newKeySet();
    private final Map<String, Long> failed = new ConcurrentHashMap<>();
    private final Map<String, Integer> attempts = new HashMap<>();
    private final AtomicBoolean scheduled = new AtomicBoolean();
    private volatile MineSkinClient client;
    private volatile long nextAllowedAt;
    private volatile boolean stopped;

    public TextureQueue(TextureCache cache, HttpClient http, ScheduledExecutorService executor,
                        MineSkinClient client, Logger log) {
        this.cache = cache;
        this.http = http;
        this.executor = executor;
        this.client = client;
        this.log = log;
    }

    public void client(MineSkinClient client) {
        this.client = client;
    }

    public void stop() {
        stopped = true;
    }

    public void ensure(String code) {
        if (cache.has(code)) {
            return;
        }
        Long failedAt = failed.get(code);
        if (failedAt != null) {
            if (failedAt == PERMANENT || System.currentTimeMillis() - failedAt < RETRY_FAILED_AFTER_MS) {
                return;
            }
            failed.remove(code);
        }
        if (!pending.add(code)) {
            return;
        }
        queue.addLast(code);
        schedule();
    }

    public void retryFailed() {
        failed.clear();
    }

    public boolean isPending(String code) {
        return pending.contains(code);
    }

    public boolean hasFailed(String code) {
        return failed.containsKey(code);
    }

    public SortedSet<String> pendingCodes() {
        return new TreeSet<>(pending);
    }

    public List<Failure> failures() {
        List<Failure> out = new ArrayList<>();
        for (String code : new TreeSet<>(failed.keySet())) {
            Long since = failed.get(code);
            out.add(new Failure(code, since != null && since == PERMANENT));
        }
        return out;
    }

    public long waitMillis() {
        return nextAllowedAt - System.currentTimeMillis();
    }

    private void schedule() {
        if (stopped || !scheduled.compareAndSet(false, true)) {
            return;
        }
        long delay = Math.max(0, nextAllowedAt - System.currentTimeMillis());
        try {
            executor.schedule(this::runNext, delay, TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException e) {
            scheduled.set(false);
        }
    }

    private void runNext() {
        try {
            String code = queue.pollFirst();
            if (code != null) {
                generate(code);
            }
        } catch (Throwable t) {
            log.log(Level.WARNING, "Unexpected error while generating a flag texture", t);
        } finally {
            scheduled.set(false);
            if (!queue.isEmpty()) {
                schedule();
            }
        }
    }

    private void generate(String code) {
        byte[] png;
        try {
            png = Countries.UNKNOWN.equals(code) ? FlagSkin.unknown() : FlagSkin.forCountry(http, code);
        } catch (FileNotFoundException e) {
            giveUp(code, "no flag image exists for " + code, true);
            return;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
        } catch (Exception e) {
            retry(code, "could not build the flag image: " + e.getMessage());
            return;
        }

        MineSkinClient.Result result = client.generate(png, "OnlyFlags-" + code);
        if (result.hash() != null) {
            cache.put(code, result.hash());
            pending.remove(code);
            attempts.remove(code);
            nextAllowedAt = System.currentTimeMillis() + MIN_GAP_MS;
            log.info("Flag texture ready: " + code);
        } else if (result.retryAfterMs() > 0) {
            queue.addFirst(code);
            nextAllowedAt = System.currentTimeMillis() + result.retryAfterMs();
            log.warning("MineSkin rate limit reached - pausing generation for "
                    + (result.retryAfterMs() / 1000) + "s");
        } else {
            retry(code, result.error());
        }
    }

    private void retry(String code, String reason) {
        int tries = attempts.merge(code, 1, Integer::sum);
        if (tries >= MAX_ATTEMPTS) {
            giveUp(code, reason, false);
            return;
        }
        log.warning("Flag " + code + " failed (" + reason + "), will retry (" + tries + "/" + (MAX_ATTEMPTS - 1) + ")");
        queue.addLast(code);
        nextAllowedAt = System.currentTimeMillis() + RETRY_BACKOFF_MS * tries;
    }

    private void giveUp(String code, String reason, boolean permanent) {
        attempts.remove(code);
        pending.remove(code);
        failed.put(code, permanent ? PERMANENT : System.currentTimeMillis());
        log.warning("Could not create the " + code + " flag texture: " + reason
                + (permanent ? " (fallback head is used)" : " (fallback head is used, trying again in 30 minutes)"));
    }
}
