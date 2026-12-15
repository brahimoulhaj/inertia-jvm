package com.azayr.inertia.spring;

import com.azayr.inertia.Inertia;
import com.azayr.inertia.InertiaEngine;
import com.azayr.inertia.servlet.InertiaServlets;
import com.azayr.inertia.servlet.ServletInertiaRequest;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.MessageSource;
import org.springframework.validation.BindException;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.ModelAndView;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.Map;

/** Sends Inertia users whose input failed {@code @Valid} back to the form, with the errors. */
class InertiaValidationExceptionResolver implements HandlerExceptionResolver {

    private final InertiaEngine engine;
    private final MessageSource messages;

    InertiaValidationExceptionResolver(InertiaEngine engine, MessageSource messages) {
        this.engine = engine;
        this.messages = messages;
    }

    @Override
    public ModelAndView resolveException(HttpServletRequest request, HttpServletResponse response,
                                         Object handler, Exception exception) {
        if (!new ServletInertiaRequest(request).isInertia()) {
            return null;
        }
        Map<String, List<String>> errors = errors(exception);
        if (errors == null) {
            return null;
        }
        try {
            InertiaServlets.send(engine, Inertia.back().errors(errors), request, response);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return new ModelAndView();
    }

    private Map<String, List<String>> errors(Exception exception) {
        if (exception instanceof HandlerMethodValidationException invalid) {
            // A failed return value is the application's fault, not the user's
            return invalid.isForReturnValue() ? null : InertiaErrors.from(invalid, messages);
        }
        BindingResult result = exception instanceof MethodArgumentNotValidException invalid ? invalid.getBindingResult()
                : exception instanceof BindException invalid ? invalid.getBindingResult() : null;
        return result == null ? null : InertiaErrors.from(result, messages);
    }
}
