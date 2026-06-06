package com.nexus.shield.core.annotation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a controller class or handler method as requiring nexus-shield payload encryption.
 * Used by {@code ShieldContextFilter} in opt-in mode ({@code nexus.shield.default-mode=opt-in})
 * to identify endpoints that must be shielded even when no global pattern matches.
 * Takes precedence over {@link Unshielded} when both are present on the same element.
 */
@Documented
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
public @interface Shielded {

}
