package com.azayr.inertia.spring;

import org.springframework.context.MessageSource;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.validation.Errors;
import org.springframework.validation.FieldError;
import org.springframework.validation.ObjectError;
import org.springframework.validation.method.MethodValidationResult;
import org.springframework.validation.method.ParameterErrors;
import org.springframework.validation.method.ParameterValidationResult;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Converts Spring validation results for {@code InertiaRedirect.errors}:
 *
 * <pre>{@code
 * if (result.hasErrors()) {
 *     return Inertia.back().errors(InertiaErrors.from(result));
 * }
 * }</pre>
 *
 * <p>Nested fields use dots, as Inertia's form helper expects: {@code items[0].name} becomes
 * {@code items.0.name}. Errors of the object as a whole are keyed by the object name.
 */
public final class InertiaErrors {

    private InertiaErrors() {
    }

    /** Errors with their default messages. */
    public static Map<String, List<String>> from(Errors errors) {
        return from(errors, null);
    }

    /** Errors with messages looked up for the current locale. */
    public static Map<String, List<String>> from(Errors errors, MessageSource messages) {
        Map<String, List<String>> result = new LinkedHashMap<>();
        collect(errors, messages, result);
        return result;
    }

    static Map<String, List<String>> from(MethodValidationResult validation, MessageSource messages) {
        Map<String, List<String>> result = new LinkedHashMap<>();
        for (ParameterValidationResult parameter : validation.getParameterValidationResults()) {
            if (parameter instanceof ParameterErrors errors) {
                collect(errors, messages, result);
            } else {
                String name = parameter.getMethodParameter().getParameterName();
                for (MessageSourceResolvable error : parameter.getResolvableErrors()) {
                    add(result, name == null ? "parameter" : name, message(error, messages));
                }
            }
        }
        return result;
    }

    private static void collect(Errors errors, MessageSource messages, Map<String, List<String>> result) {
        for (ObjectError error : errors.getAllErrors()) {
            String key = error instanceof FieldError field
                    ? field.getField().replaceAll("\\[['\"]?([^\\]'\"]*)['\"]?]", ".$1")
                    : error.getObjectName();
            add(result, key, message(error, messages));
        }
    }

    private static void add(Map<String, List<String>> result, String key, String message) {
        result.computeIfAbsent(key, k -> new ArrayList<>()).add(message);
    }

    private static String message(MessageSourceResolvable error, MessageSource messages) {
        if (messages != null) {
            return messages.getMessage(error, LocaleContextHolder.getLocale());
        }
        return error.getDefaultMessage() != null ? error.getDefaultMessage() : "Invalid value";
    }
}
