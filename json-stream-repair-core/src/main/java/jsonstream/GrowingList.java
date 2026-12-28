package jsonstream;

import java.util.AbstractList;
import java.util.Arrays;
import java.util.List;
import java.util.RandomAccess;

/**
 * An append-only list that hands out immutable views in constant time. Slots below a view's size are
 * never written again, so views can share the array with the list that keeps growing.
 */
final class GrowingList<T> {
    private static final Object[] EMPTY = {};

    private Object[] items = EMPTY;
    private int size;

    void add(T item) {
        if (size == items.length) {
            items = Arrays.copyOf(items, Math.max(4, size * 2));
        }
        items[size++] = item;
    }

    int size() {
        return size;
    }

    /** Returns the current items, followed by {@code tail} unless it is null. */
    List<T> view(T tail) {
        return new View<>(items, size, tail);
    }

    private static final class View<T> extends AbstractList<T> implements RandomAccess {
        private final Object[] items;
        private final int size;
        private final T tail;

        View(Object[] items, int size, T tail) {
            this.items = items;
            this.size = size;
            this.tail = tail;
        }

        @Override
        @SuppressWarnings("unchecked")
        public T get(int index) {
            if (index == size && tail != null) {
                return tail;
            }
            if (index < 0 || index >= size) {
                throw new IndexOutOfBoundsException(index);
            }
            return (T) items[index];
        }

        @Override
        public int size() {
            return tail == null ? size : size + 1;
        }
    }
}
