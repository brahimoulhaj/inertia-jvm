package com.azayr.inertia.spring;

import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.web.method.support.HandlerMethodReturnValueHandler;
import org.springframework.web.method.support.HandlerMethodReturnValueHandlerComposite;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.handler.HandlerExceptionResolverComposite;
import org.springframework.web.servlet.mvc.method.annotation.ExceptionHandlerExceptionResolver;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerAdapter;

import java.util.ArrayList;
import java.util.List;

/**
 * Moves the Inertia handler in front of Spring's own. Spring asks custom handlers last, after the
 * one for {@code @ResponseBody}, which would serialize the result object to JSON in a
 * {@code @RestController}.
 */
class InertiaHandlerPrioritizer implements BeanPostProcessor {

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) {
        if (bean instanceof RequestMappingHandlerAdapter adapter) {
            adapter.setReturnValueHandlers(prioritize(adapter.getReturnValueHandlers()));
        } else if (bean instanceof HandlerExceptionResolverComposite composite) {
            for (HandlerExceptionResolver resolver : composite.getExceptionResolvers()) {
                if (resolver instanceof ExceptionHandlerExceptionResolver handlers) {
                    HandlerMethodReturnValueHandlerComposite current = handlers.getReturnValueHandlers();
                    handlers.setReturnValueHandlers(prioritize(current == null ? null : current.getHandlers()));
                }
            }
        }
        return bean;
    }

    private static List<HandlerMethodReturnValueHandler> prioritize(List<HandlerMethodReturnValueHandler> handlers) {
        List<HandlerMethodReturnValueHandler> result = new ArrayList<>();
        if (handlers != null) {
            handlers.stream().filter(InertiaReturnValueHandler.class::isInstance).forEach(result::add);
            handlers.stream().filter(handler -> !(handler instanceof InertiaReturnValueHandler)).forEach(result::add);
        }
        return result;
    }
}
