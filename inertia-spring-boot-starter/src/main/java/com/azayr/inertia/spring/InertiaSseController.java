package com.azayr.inertia.spring;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** Exposes the opt-in SSE stream endpoint for Inertia live props ({@code inertia.live.sse.enabled=true}). */
@RequestMapping
@ResponseBody
class InertiaSseController {

    private final InertiaSseBroker broker;

    InertiaSseController(InertiaSseBroker broker) {
        this.broker = broker;
    }

    @GetMapping(path = "${inertia.live.sse.path:/_inertia/sse}/{channel}", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    SseEmitter stream(@PathVariable String channel) {
        return broker.subscribe(channel);
    }
}
