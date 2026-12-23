package dev.voldechse.replayframework.api.document.codec.reflect;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Sets the key of a record component in a {@link RecordCodec}. Without it the
 * key is the component's name.
 *
 * <pre>{@code
 * record Storage(@DocumentName("bucket-name") String bucket) {}
 * }</pre>
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.RECORD_COMPONENT})
public @interface DocumentName {

    /** {@return the key} */
    String value();

    /** {@return former keys, tried in order when the key is absent} */
    String[] aliases() default {};
}
