package org.thingai.base.dao.annotations;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Retention(RetentionPolicy.RUNTIME)
@Target(ElementType.TYPE)
public @interface DaoTable {
    String name();

    /**
     * Schema version for this table. Increment whenever the entity's fields
     * change in a way that requires a DDL migration. Must be >= 1.
     * Defaults to 1 — existing entities without an explicit version are unaffected.
     */
    int version() default 1;
}