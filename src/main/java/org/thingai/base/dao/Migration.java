package org.thingai.base.dao;

/**
 * Describes a single migration step between two consecutive table versions.
 *
 * <p>Usage example:
 * <pre>
 *   new Migration(1, 2) {
 *       {@literal @}Override
 *       public void migrate(MigrationContext ctx) {
 *           ctx.execSQL("ALTER TABLE users ADD COLUMN age INTEGER DEFAULT 0");
 *       }
 *   }
 * </pre>
 */
public abstract class Migration {
    public final int fromVersion;
    public final int toVersion;

    public Migration(int fromVersion, int toVersion) {
        if (fromVersion < 1 || toVersion <= fromVersion) {
            throw new IllegalArgumentException(
                "Invalid migration range: " + fromVersion + " -> " + toVersion
            );
        }
        this.fromVersion = fromVersion;
        this.toVersion   = toVersion;
    }

    /**
     * Implement this method to apply schema changes for this migration step.
     * All statements run inside a single transaction — if any throws, the
     * whole migration for that table is rolled back.
     *
     * @param ctx migration context providing {@link MigrationContext#execSQL}
     */
    public abstract void migrate(MigrationContext ctx);
}
