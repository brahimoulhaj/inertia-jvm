package com.azayr.inertia.servlet;

import com.azayr.inertia.InertiaRequest;
import com.azayr.inertia.InertiaSession;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletRequestWrapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;

import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** {@link InertiaRequest} for a servlet request. */
public final class ServletInertiaRequest implements InertiaRequest {

    private final HttpServletRequest request;

    public ServletInertiaRequest(HttpServletRequest request) {
        this.request = request;
    }

    @Override
    public String method() {
        return request.getMethod();
    }

    @Override
    public String header(String name) {
        return request.getHeader(name);
    }

    @Override
    public String url() {
        // On error and forward dispatches, the page belongs to the URL the browser requested
        Object errorUri = request.getAttribute(RequestDispatcher.ERROR_REQUEST_URI);
        if (errorUri != null) {
            return withQuery(errorUri, request.getAttribute(RequestDispatcher.ERROR_QUERY_STRING));
        }
        Object forwardedUri = request.getAttribute(RequestDispatcher.FORWARD_REQUEST_URI);
        if (forwardedUri != null) {
            return withQuery(forwardedUri, request.getAttribute(RequestDispatcher.FORWARD_QUERY_STRING));
        }
        return withQuery(request.getRequestURI(), request.getQueryString());
    }

    @Override
    public String fullUrl() {
        return withQuery(request.getRequestURL(), request.getQueryString());
    }

    @Override
    public String contextPath() {
        return request.getContextPath();
    }

    @Override
    public InertiaSession session() {
        return new InertiaSession() {

            @Override
            public Object get(String key) {
                HttpSession session = request.getSession(false);
                return session == null ? null : session.getAttribute(key);
            }

            @Override
            public void put(String key, Object value) {
                request.getSession().setAttribute(key, value);
            }

            @Override
            public void remove(String key) {
                HttpSession session = request.getSession(false);
                if (session != null) {
                    session.removeAttribute(key);
                }
            }
        };
    }

    @Override
    public Map<String, String> headers() {
        Map<String, String> result = new LinkedHashMap<>();
        Enumeration<String> names = request.getHeaderNames();
        if (names != null) {
            while (names.hasMoreElements()) {
                String name = names.nextElement();
                String value = request.getHeader(name);
                if (value != null) {
                    result.put(name.toLowerCase(Locale.ROOT), value);
                }
            }
        }
        return result;
    }

    @Override
    public String routeUri() {
        Object pattern = request.getAttribute("org.springframework.web.servlet.HandlerMapping.bestMatchingPattern");
        return pattern != null ? pattern.toString() : "";
    }

    @Override
    public String routeAction() {
        Object handler = request.getAttribute("org.springframework.web.servlet.HandlerMapping.bestMatchingHandler");
        return handler != null ? handler.toString() : null;
    }

    @Override
    public <T> T unwrap(Class<T> type) {
        ServletRequest candidate = request;
        while (!type.isInstance(candidate) && candidate instanceof ServletRequestWrapper wrapper) {
            candidate = wrapper.getRequest();
        }
        return type.isInstance(candidate) ? type.cast(candidate) : null;
    }

    private static String withQuery(Object uri, Object query) {
        return query == null ? uri.toString() : uri + "?" + query;
    }
}
