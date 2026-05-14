package org.thingai.sdk.ai.vector.define;

/**
 * Wraps a single result from {@code vector_quantize_scan}: the deserialized entity and its
 * distance from the query vector under whichever {@link DistanceMetric} was registered.
 *
 * @param <T> the entity type managed by the DAO
 */
public final class VectorSearchResult<T> {
    private final T entity;
    private final double distance;

    public VectorSearchResult(T entity, double distance) {
        this.entity = entity;
        this.distance = distance;
    }

    /** The entity deserialized from the main table. */
    public T getEntity() {
        return entity;
    }

    /**
     * The distance from the query vector. The unit depends on the metric chosen in
     * {@code initVectorSearch} (e.g. L2, COSINE, DOT …).
     */
    public double getDistance() {
        return distance;
    }

    @Override
    public String toString() {
        return "VectorSearchResult{distance=" + distance + ", entity=" + entity + "}";
    }
}
