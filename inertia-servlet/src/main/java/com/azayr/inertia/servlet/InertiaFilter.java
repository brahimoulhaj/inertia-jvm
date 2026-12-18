package com.azayr.inertia.servlet;

import com.azayr.inertia.Inertia;
import com.azayr.inertia.InertiaEngine;
import com.azayr.inertia.InertiaReply;
import com.azayr.inertia.InertiaRequest;
import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;

import java.io.IOException;
import java.io.PrintWriter;
import java.util.Optional;

/**
 * Applies the protocol to responses the application creates by other means than Inertia results.
 * It answers stale asset versions, adapts redirects (a security framework's login redirect, for
 * example) and sends the user back when a handler returns an empty {@code 200}.
 *
 * <p>Map it to all paths, in front of every filter that may redirect, for the {@code REQUEST} and
 * {@code ASYNC} dispatcher types.
 */
public final class InertiaFilter implements Filter {

    private static final String RESPONSE = InertiaFilter.class.getName() + ".response";

    private final InertiaEngine engine;

    public InertiaFilter(InertiaEngine engine) {
        this.engine = engine;
    }

    @Override
    public void doFilter(ServletRequest servletRequest, ServletResponse servletResponse, FilterChain chain)
            throws IOException, ServletException {
        if (!(servletRequest instanceof HttpServletRequest request)
                || !(servletResponse instanceof HttpServletResponse response)) {
            chain.doFilter(servletRequest, servletResponse);
            return;
        }
        InertiaServlets.addVary(response);
        InertiaRequest inertia = new ServletInertiaRequest(request);
        if (request.getAttribute(RESPONSE) == null) {
            Optional<InertiaReply> reply = engine.intercept(inertia);
            if (reply.isPresent()) {
                InertiaServlets.write(reply.get(), response);
                return;
            }
        }
        if (!inertia.isInertia()) {
            chain.doFilter(request, response);
            return;
        }

        // An async dispatch continues with the response that was wrapped before it
        Object earlier = request.getAttribute(RESPONSE);
        InertiaAwareResponse wrapped;
        if (earlier instanceof InertiaAwareResponse existing) {
            wrapped = existing;
        } else {
            wrapped = new InertiaAwareResponse(response, inertia);
            request.setAttribute(RESPONSE, wrapped);
        }

        chain.doFilter(request, wrapped);
        if (!request.isAsyncStarted()) {
            wrapped.complete();
        }
    }

    private final class InertiaAwareResponse extends HttpServletResponseWrapper {

        private final InertiaRequest request;
        private boolean bodyOpened;

        InertiaAwareResponse(HttpServletResponse response, InertiaRequest request) {
            super(response);
            this.request = request;
        }

        @Override
        public void sendRedirect(String location) throws IOException {
            sendRedirect(location, SC_FOUND, true);
        }

        @Override
        public void sendRedirect(String location, boolean clearBuffer) throws IOException {
            sendRedirect(location, SC_FOUND, clearBuffer);
        }

        @Override
        public void sendRedirect(String location, int status) throws IOException {
            sendRedirect(location, status, true);
        }

        @Override
        public void sendRedirect(String location, int status, boolean clearBuffer) throws IOException {
            if (isCommitted()) {
                throw new IllegalStateException("The response has already been committed");
            }
            if (clearBuffer) {
                resetBuffer();
            }
            InertiaServlets.write(engine.redirect(request, status, location), this);
            flushBuffer();
        }

        @Override
        public ServletOutputStream getOutputStream() throws IOException {
            bodyOpened = true;
            return super.getOutputStream();
        }

        @Override
        public PrintWriter getWriter() throws IOException {
            bodyOpened = true;
            return super.getWriter();
        }

        /** Adapts what the handler left in the response, unless it has already been sent. */
        void complete() throws IOException {
            if (isCommitted()) {
                return;
            }
            String location = getHeader("Location");
            if (getStatus() >= 300 && getStatus() < 400 && location != null) {
                InertiaReply reply = engine.redirect(request, getStatus(), location);
                if (reply.status() != getStatus()) {
                    if (!reply.headers().containsKey("Location")) {
                        setHeader("Location", null);
                    }
                    InertiaServlets.write(reply, this);
                }
            } else if (getStatus() == SC_OK && !bodyOpened) {
                InertiaServlets.write(engine.respond(Inertia.back(), request), this);
            }
        }
    }
}
