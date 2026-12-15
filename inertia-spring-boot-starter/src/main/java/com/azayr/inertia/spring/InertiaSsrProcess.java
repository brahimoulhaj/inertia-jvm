package com.azayr.inertia.spring;

import com.azayr.inertia.ssr.SsrProcess;
import org.springframework.context.SmartLifecycle;

/** Runs the Node SSR server for as long as the application context. */
class InertiaSsrProcess implements SmartLifecycle {

    private final SsrProcess process;

    InertiaSsrProcess(InertiaProperties.Process properties) {
        this.process = new SsrProcess(properties.command(), properties.entry());
    }

    @Override
    public void start() {
        process.start();
    }

    @Override
    public void stop() {
        process.close();
    }

    @Override
    public boolean isRunning() {
        return process.isRunning();
    }
}
