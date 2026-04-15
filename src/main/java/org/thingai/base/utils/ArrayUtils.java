package org.thingai.base.utils;

import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

public final class ArrayUtils {

    private ArrayUtils() {}

    // ── Array creation & copy ────────────────────────────────────────────

    @SuppressWarnings("unchecked")
    public static <T> T[] newArray(Class<T> type, int size) {
        return (T[]) Array.newInstance(type, size);
    }

    @SuppressWarnings("unchecked")
    public static <T> T[] copyOf(T[] source, int newLength) {
        T[] result = (T[]) Array.newInstance(source.getClass().getComponentType(), newLength);
        System.arraycopy(source, 0, result, 0, Math.min(source.length, newLength));
        return result;
    }

    public static <T> T[] append(T[] array, T element) {
        T[] result = copyOf(array, array.length + 1);
        result[array.length] = element;
        return result;
    }

    @SuppressWarnings("unchecked")
    public static <T> T[] concat(T[] first, T[] second) {
        T[] result = (T[]) Array.newInstance(
                first.getClass().getComponentType(),
                first.length + second.length);
        System.arraycopy(first, 0, result, 0, first.length);
        System.arraycopy(second, 0, result, first.length, second.length);
        return result;
    }

    // ── Search & manipulation ────────────────────────────────────────────

    public static <T> boolean contains(T[] array, T target) {
        return indexOf(array, target) >= 0;
    }

    public static <T> int indexOf(T[] array, T target) {
        for (int i = 0; i < array.length; i++) {
            if (Objects.equals(array[i], target)) {
                return i;
            }
        }
        return -1;
    }

    @SuppressWarnings("unchecked")
    public static <T> T[] removeAt(T[] array, int index) {
        if (index < 0 || index >= array.length) {
            throw new ArrayIndexOutOfBoundsException(
                    "index " + index + " out of bounds for length " + array.length);
        }
        T[] result = (T[]) Array.newInstance(
                array.getClass().getComponentType(),
                array.length - 1);
        System.arraycopy(array, 0, result, 0, index);
        System.arraycopy(array, index + 1, result, index, array.length - index - 1);
        return result;
    }

    @SuppressWarnings("unchecked")
    public static <T> T[] insertAt(T[] array, int index, T element) {
        if (index < 0 || index > array.length) {
            throw new ArrayIndexOutOfBoundsException(
                    "index " + index + " out of bounds for length " + array.length);
        }
        T[] result = (T[]) Array.newInstance(
                array.getClass().getComponentType(),
                array.length + 1);
        System.arraycopy(array, 0, result, 0, index);
        result[index] = element;
        System.arraycopy(array, index, result, index + 1, array.length - index);
        return result;
    }

    // ── Functional operations ────────────────────────────────────────────

    @SuppressWarnings("unchecked")
    public static <T> T[] filter(T[] array, Predicate<T> predicate) {
        int count = 0;
        for (T element : array) {
            if (predicate.test(element)) {
                count++;
            }
        }
        T[] result = (T[]) Array.newInstance(
                array.getClass().getComponentType(), count);
        int idx = 0;
        for (T element : array) {
            if (predicate.test(element)) {
                result[idx++] = element;
            }
        }
        return result;
    }

    public static <T, R> Object[] map(T[] array, Function<T, R> mapper) {
        Object[] result = new Object[array.length];
        for (int i = 0; i < array.length; i++) {
            result[i] = mapper.apply(array[i]);
        }
        return result;
    }

    public static <T> void forEach(T[] array, Consumer<T> action) {
        for (T element : array) {
            action.accept(element);
        }
    }

    // ── Conversion helpers ───────────────────────────────────────────────

    @SuppressWarnings("unchecked")
    public static <T> T[] fromCollection(Collection<T> collection, Class<T> type) {
        T[] result = (T[]) Array.newInstance(type, collection.size());
        int idx = 0;
        for (T element : collection) {
            result[idx++] = element;
        }
        return result;
    }

    public static Object[] fromIterator(Iterator<?> iterator) {
        ArrayList<Object> temp = new ArrayList<>();
        while (iterator.hasNext()) {
            temp.add(iterator.next());
        }
        return temp.toArray();
    }
}
