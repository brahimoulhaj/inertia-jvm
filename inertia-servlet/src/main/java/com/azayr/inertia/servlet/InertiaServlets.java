package com.azayr.inertia.servlet;

import com.azayr.inertia.InertiaEngine;
import com.azayr.inertia.InertiaHeaders;
import com.azayr.inertia.InertiaReply;
import com.azayr.inertia.InertiaResult;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/** Answers servlet requests with Inertia results. */
public final class InertiaServlets {

    private InertiaServlets() {
    }

    /**
     * Responds to a request, for example from {@code HttpServlet#doGet}:
     * {@code InertiaServlets.send(engine, Inertia.render("Home"), request, response)}.
     */
    public static void send(InertiaEngine engine, InertiaResult result,
                            HttpServletRequest request, HttpServletResponse response) throws IOException {
        write(engine.respond(result, new ServletInertiaRequest(request)), response);
    }

    /** Writes a pre-built {@link InertiaReply} to the servlet response. */
    public static void write(InertiaReply reply, HttpServletResponse response) throws IOException {
        response.setStatus(reply.status());
        reply.headers().forEach((name, value) -> {
            switch (name) {
                case "Vary" -> addVary(response, value);
                case "Content-Type" -> response.setContentType(value);
                default -> response.setHeader(name, value);
            }
        });
        if (!reply.body().isEmpty()) {
            byte[] body = reply.body().getBytes(StandardCharsets.UTF_8);
            response.setContentLength(body.length);
            response.getOutputStream().write(body);
        }
    }

    static void addVary(HttpServletResponse response) {
        addVary(response, InertiaHeaders.INERTIA);
    }

    static void addVary(HttpServletResponse response, String values) {
        for (String part : values.split(",")) {
            String token = part.trim();
            if (token.isEmpty()) {
                continue;
            }
            String lower = token.toLowerCase(Locale.ROOT);
            boolean present = response.getHeaders("Vary").stream()
                    .anyMatch(value -> value.toLowerCase(Locale.ROOT).contains(lower));
            if (!present) {
                response.addHeader("Vary", token);
            }
        }
    }
}
