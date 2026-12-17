package com.azayr.inertia.spring;

import com.azayr.inertia.InertiaEngine;
import com.azayr.inertia.InertiaReply;
import com.azayr.inertia.InertiaRequest;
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

/**
 * Turns {@code @Valid} and {@link Precognition} failures into Inertia validation responses:
 * session-flashed redirects for Inertia visits, {@code 422} JSON for {@code useHttp} clients, and
 * filtered {@code 422}/{@code 204} responses for Precognition live validation.
 */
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
        if (exception instanceof Precognition.PrecognitionSuccessException) {
            return write(engine.precognitionSuccess(), response);
        }
        InertiaRequest inertia = new ServletInertiaRequest(request);
        if (exception instanceof Precognition.ValidationFailedException failed) {
            return write(engine.validationErrors(failed.errors, inertia), response);
        }
        if (!inertia.isInertia() && !inertia.isPrecognition() && !inertia.wantsJson()) {
            return null;
        }
        Map<String, List<String>> errors = errors(exception);
        if (errors == null) {
            return null;
        }
        return write(engine.validationErrors(errors, inertia), response);
    }

    private static ModelAndView write(InertiaReply reply, HttpServletResponse response) {
        try {
            InertiaServlets.write(reply, response);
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
