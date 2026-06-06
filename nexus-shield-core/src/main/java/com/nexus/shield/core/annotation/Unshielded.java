package com.nexus.shield.core.annotation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a controller class or handler method as explicitly opting out of nexus-shield encryption.
 * {@code ShieldContextFilter} bypasses the shield filter chain for matching endpoints,
 * recording {@link com.nexus.shield.common.ShieldOutcome#BYPASS_ACTIVE} in the audit log.
 * Evaluated after unshielded-pattern config but before {@link Shielded}.
 */
@Documented
@Target({ElementType.TYPE, ElementType.METHOD})
@Retention(RetentionPolicy.RUNTIME)
public @interface Unshielded {

}
