package dev.voldechse.replayframework.api.document.codec.reflect;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Lets a record component be {@code null}, for a value that may be "not set"
 * or "not measured". An absent key or a JSON {@code null} reads as
 * {@code null}; a {@code null} component is left out when writing, as every
 * {@code null} component is.
 *
 * <p>Prefer {@link java.util.Optional} in new types. This annotation is for
 * types whose {@code null} is already part of their contract, such as file
 * formats written before the kit. A primitive component cannot be
 * {@code null}, so annotating one fails when the codec is created.</p>
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.RECORD_COMPONENT})
public @interface DocumentNullable {
}
