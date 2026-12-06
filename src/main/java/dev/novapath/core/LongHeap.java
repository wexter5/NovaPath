package dev.novapath.core;

/** Min-heap of (priority, nodeKey, g) triples with lazy deletion. */
public final class LongHeap {
    private double[] priority = new double[1024];
    private long[] key = new long[1024];
    private double[] g = new double[1024];
    private int size;

    public boolean isEmpty() {
        return size == 0;
    }

    public int size() {
        return size;
    }

    public void push(double p, long k, double gValue) {
        if (size == priority.length) {
            int cap = size << 1;
            priority = java.util.Arrays.copyOf(priority, cap);
            key = java.util.Arrays.copyOf(key, cap);
            g = java.util.Arrays.copyOf(g, cap);
        }
        int i = size++;
        priority[i] = p;
        key[i] = k;
        g[i] = gValue;
        siftUp(i);
    }

    public boolean pop() {
        if (size == 0) {
            return false;
        }
        size--;
        if (size > 0) {
            priority[0] = priority[size];
            key[0] = key[size];
            g[0] = g[size];
            siftDown(0);
        }
        return true;
    }

    public double priority() {
        return priority[0];
    }

    public long key() {
        return key[0];
    }

    public double g() {
        return g[0];
    }

    private void siftUp(int i) {
        while (i > 0) {
            int parent = (i - 1) >>> 1;
            if (priority[parent] <= priority[i]) {
                break;
            }
            swap(i, parent);
            i = parent;
        }
    }

    private void siftDown(int i) {
        while (true) {
            int left = (i << 1) + 1;
            if (left >= size) {
                break;
            }
            int right = left + 1;
            int smallest = right < size && priority[right] < priority[left] ? right : left;
            if (priority[i] <= priority[smallest]) {
                break;
            }
            swap(i, smallest);
            i = smallest;
        }
    }

    private void swap(int a, int b) {
        double p = priority[a];
        priority[a] = priority[b];
        priority[b] = p;
        long k = key[a];
        key[a] = key[b];
        key[b] = k;
        double gv = g[a];
        g[a] = g[b];
        g[b] = gv;
    }
}
