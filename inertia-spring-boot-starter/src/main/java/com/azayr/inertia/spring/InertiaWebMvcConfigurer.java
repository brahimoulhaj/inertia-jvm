package com.azayr.inertia.spring;

import com.azayr.inertia.InertiaEngine;
import org.springframework.context.MessageSource;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.HandlerMethodReturnValueHandler;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.mvc.method.annotation.ExceptionHandlerExceptionResolver;

import java.util.List;

class InertiaWebMvcConfigurer implements WebMvcConfigurer {

    private final InertiaEngine engine;
    private final MessageSource messages;

    InertiaWebMvcConfigurer(InertiaEngine engine, MessageSource messages) {
        this.engine = engine;
        this.messages = messages;
    }

    @Override
    public void addArgumentResolvers(List<HandlerMethodArgumentResolver> resolvers) {
        resolvers.add(new PrecognitionArgumentResolver());
    }

    @Override
    public void addReturnValueHandlers(List<HandlerMethodReturnValueHandler> handlers) {
        handlers.add(new InertiaReturnValueHandler(engine));
    }

    @Override
    public void extendHandlerExceptionResolvers(List<HandlerExceptionResolver> resolvers) {
        // After the application's @ExceptionHandler methods, before Spring's default error responses
        int index = 0;
        for (int i = 0; i < resolvers.size(); i++) {
            if (resolvers.get(i) instanceof ExceptionHandlerExceptionResolver) {
                index = i + 1;
            }
        }
        resolvers.add(index, new InertiaValidationExceptionResolver(engine, messages));
    }
}
