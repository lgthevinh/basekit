package org.thingai.sdk.ai.vector.dao;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a {@code float[]} field as a vector embedding column.
 *
 * <p>Must be used alongside {@link org.thingai.base.dao.annotations.DaoColumn @DaoColumn}
 * on a field of type {@code float[]}. When present, {@link DaoVectorSqlite} serializes the
 * array to little-endian IEEE 754 bytes on write and deserializes back to {@code float[]}
 * on read.
 *
 * <p>Using this annotation on a non-{@code float[]} field results in a {@link ClassCastException}
 * at runtime.
 */
@Target(ElementType.FIELD)
@Retention(RetentionPolicy.RUNTIME)
public @interface DaoEmbedding {
}
