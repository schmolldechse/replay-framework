package dev.voldechse.replayframework.api.document.codec.reflect;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Leaves a record component out of a {@link RecordCodec}. It is never
 * written; on reading it gets Java's default: {@code null}, zero,
 * {@code false} or an empty {@link java.util.Optional}.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.RECORD_COMPONENT})
public @interface DocumentIgnore {
}
