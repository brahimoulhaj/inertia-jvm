package com.azayr.inertia.spring;

import com.azayr.inertia.InertiaEngine;
import com.azayr.inertia.InertiaResponse;
import com.azayr.inertia.InertiaResult;
import com.azayr.inertia.servlet.InertiaServlets;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.MethodParameter;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.util.Assert;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodReturnValueHandler;
import org.springframework.web.method.support.ModelAndViewContainer;

/** Lets controllers and exception handlers return an {@link InertiaResult}. */
class InertiaReturnValueHandler implements HandlerMethodReturnValueHandler {

    private final InertiaEngine engine;

    InertiaReturnValueHandler(InertiaEngine engine) {
        this.engine = engine;
    }

    @Override
    public boolean supportsReturnType(MethodParameter returnType) {
        return InertiaResult.class.isAssignableFrom(returnType.getParameterType());
    }

    @Override
    public void handleReturnValue(Object value, MethodParameter returnType, ModelAndViewContainer container,
                                  NativeWebRequest webRequest) throws Exception {
        Assert.state(value != null, () -> "A null Inertia result was returned by " + returnType.getExecutable());
        HttpServletRequest request = webRequest.getNativeRequest(HttpServletRequest.class);
        HttpServletResponse response = webRequest.getNativeResponse(HttpServletResponse.class);
        Assert.state(request != null && response != null, "Inertia needs a servlet request");

        InertiaResult result = (InertiaResult) value;
        if (result instanceof InertiaResponse page && page.encryptHistory() == null) {
            EncryptHistory annotation = findEncryptHistory(returnType);
            if (annotation != null) {
                page.encryptHistory(annotation.value());
            }
        }
        container.setRequestHandled(true);
        InertiaServlets.send(engine, result, request, response);
    }

    private static EncryptHistory findEncryptHistory(MethodParameter returnType) {
        EncryptHistory onMethod = AnnotatedElementUtils.findMergedAnnotation(returnType.getExecutable(), EncryptHistory.class);
        if (onMethod != null) {
            return onMethod;
        }
        return AnnotatedElementUtils.findMergedAnnotation(returnType.getContainingClass(), EncryptHistory.class);
    }
}
