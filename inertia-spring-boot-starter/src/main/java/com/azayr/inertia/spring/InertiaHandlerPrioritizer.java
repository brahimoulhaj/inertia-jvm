package com.azayr.inertia.spring;

import com.azayr.inertia.servlet.ServletInertiaRequest;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.core.MethodParameter;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.validation.Errors;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.HandlerMethodReturnValueHandler;
import org.springframework.web.method.support.HandlerMethodReturnValueHandlerComposite;
import org.springframework.web.method.support.ModelAndViewContainer;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.handler.HandlerExceptionResolverComposite;
import org.springframework.web.servlet.mvc.method.annotation.ExceptionHandlerExceptionResolver;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerAdapter;

import java.lang.annotation.Annotation;
import java.lang.reflect.Executable;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.util.ArrayList;
import java.util.List;

/**
 * Moves the Inertia return-value handler in front of Spring's own (so {@code @RestController} does
 * not serialize {@code InertiaResult} as JSON) and wraps argument resolvers so {@code @Valid}
 * controllers automatically short-circuit Precognition requests with {@code 204} once validation
 * passes, without needing a {@link Precognition} parameter.
 */
class InertiaHandlerPrioritizer implements BeanPostProcessor {

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) {
        if (bean instanceof RequestMappingHandlerAdapter adapter) {
            adapter.setReturnValueHandlers(prioritize(adapter.getReturnValueHandlers()));
            adapter.setArgumentResolvers(wrapForPrecognition(adapter.getArgumentResolvers()));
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

    private static List<HandlerMethodArgumentResolver> wrapForPrecognition(
            List<HandlerMethodArgumentResolver> resolvers) {
        if (resolvers == null) {
            return null;
        }
        List<HandlerMethodArgumentResolver> wrapped = new ArrayList<>(resolvers.size());
        for (HandlerMethodArgumentResolver resolver : resolvers) {
            wrapped.add(resolver instanceof PrecognitionShortCircuitResolver
                    ? resolver
                    : new PrecognitionShortCircuitResolver(resolver));
        }
        return wrapped;
    }

    private static final class PrecognitionShortCircuitResolver implements HandlerMethodArgumentResolver {

        private final HandlerMethodArgumentResolver delegate;

        PrecognitionShortCircuitResolver(HandlerMethodArgumentResolver delegate) {
            this.delegate = delegate;
        }

        @Override
        public boolean supportsParameter(MethodParameter parameter) {
            return delegate.supportsParameter(parameter);
        }

        @Override
        public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
                                      NativeWebRequest webRequest, WebDataBinderFactory binderFactory) throws Exception {
            Object value = delegate.resolveArgument(parameter, mavContainer, webRequest, binderFactory);
            Executable executable = parameter.getExecutable();
            if (parameter.getParameterIndex() == executable.getParameterCount() - 1
                    && executable instanceof Method method
                    && shouldAutoFinish(method)) {
                HttpServletRequest request = webRequest.getNativeRequest(HttpServletRequest.class);
                if (request != null && new ServletInertiaRequest(request).isPrecognition()) {
                    throw new Precognition.PrecognitionSuccessException();
                }
            }
            return value;
        }

        private static boolean shouldAutoFinish(Method method) {
            if (!AnnotatedElementUtils.hasAnnotation(method, RequestMapping.class)) {
                return false;
            }
            boolean hasValid = false;
            for (Parameter param : method.getParameters()) {
                Class<?> type = param.getType();
                if (Precognition.class.isAssignableFrom(type) || Errors.class.isAssignableFrom(type)) {
                    return false;
                }
                for (Annotation annotation : param.getAnnotations()) {
                    if (annotation instanceof Validated
                            || "jakarta.validation.Valid".equals(annotation.annotationType().getName())) {
                        hasValid = true;
                    }
                }
            }
            return hasValid;
        }
    }
}
