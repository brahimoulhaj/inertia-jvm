package com.azayr.inertia.spring;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;

import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

/**
 * Runs the Node SSR server as a child process and restarts it when it exits, so that a container
 * needs no process supervisor.
 */
class InertiaSsrProcess implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(InertiaSsrProcess.class);
    private static final long MIN_BACKOFF_MS = 1_000;
    private static final long MAX_BACKOFF_MS = 30_000;

    private final String command;
    private final Path entry;
    private volatile boolean running;
    private Process process;
    private Thread supervisor;

    InertiaSsrProcess(InertiaProperties.Process properties) {
        this.command = properties.command();
        this.entry = properties.entry().toAbsolutePath();
    }

    @Override
    public synchronized void start() {
        if (running) {
            return;
        }
        running = true;
        supervisor = new Thread(this::supervise, "inertia-ssr");
        supervisor.setDaemon(true);
        supervisor.start();
    }

    private void supervise() {
        long backoff = MIN_BACKOFF_MS;
        try {
            while (running) {
                long startedAt = System.nanoTime();
                try {
                    Process started = launch();
                    if (started == null) {
                        return;
                    }
                    log.info("Inertia SSR server started (pid {})", started.pid());
                    int code = started.waitFor();
                    if (running) {
                        log.warn("Inertia SSR server exited with code {}, restarting in {} ms", code, backoff);
                    }
                } catch (IOException e) {
                    log.error("Inertia SSR server failed to start, retrying in {} ms: {}", backoff, e.toString());
                }
                boolean healthy = System.nanoTime() - startedAt > TimeUnit.MILLISECONDS.toNanos(MAX_BACKOFF_MS);
                backoff = healthy ? MIN_BACKOFF_MS : backoff;
                Thread.sleep(backoff);
                backoff = Math.min(backoff * 2, MAX_BACKOFF_MS);
            }
        } catch (InterruptedException e) {
            // stopped
        }
    }

    /** Synchronized with {@link #stop}, so that no process outlives the application. */
    private synchronized Process launch() throws IOException {
        if (!running) {
            return null;
        }
        process = new ProcessBuilder(command, entry.toString())
                .directory(entry.getParent().toFile())
                .inheritIO()
                .start();
        return process;
    }

    @Override
    public synchronized void stop() {
        running = false;
        if (supervisor != null) {
            supervisor.interrupt();
        }
        if (process != null && process.isAlive()) {
            process.destroy();
            try {
                if (!process.waitFor(5, TimeUnit.SECONDS)) {
                    process.destroyForcibly();
                }
            } catch (InterruptedException e) {
                process.destroyForcibly();
                Thread.currentThread().interrupt();
            }
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }
}
