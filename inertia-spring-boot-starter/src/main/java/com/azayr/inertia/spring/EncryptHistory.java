package com.azayr.inertia.spring;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Enables (or disables with {@code @EncryptHistory(false)}) Inertia history encryption for an
 * entire controller or a single handler method. An explicit {@code InertiaResponse.encryptHistory}
 * call still takes precedence.
 */
@Documented
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
public @interface EncryptHistory {

    boolean value() default true;
}
