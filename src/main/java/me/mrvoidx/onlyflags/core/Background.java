package me.mrvoidx.onlyflags.core;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

public final class Background {

    private final ThreadPoolExecutor lookups;
    private final ScheduledThreadPoolExecutor jobs;

    public Background() {
        lookups = new ThreadPoolExecutor(2, 2, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), factory("OnlyFlags-lookup"));
        lookups.allowCoreThreadTimeOut(true);
        jobs = new ScheduledThreadPoolExecutor(1, factory("OnlyFlags-jobs"));
        jobs.setRemoveOnCancelPolicy(true);
    }

    public ExecutorService lookups() {
        return lookups;
    }

    public ScheduledExecutorService jobs() {
        return jobs;
    }

    public void shutdown() {
        lookups.shutdownNow();
        jobs.shutdownNow();
    }

    private static ThreadFactory factory(String name) {
        return runnable -> {
            Thread thread = new Thread(runnable, name);
            thread.setDaemon(true);
            return thread;
        };
    }
}
