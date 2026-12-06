package dev.novapath.core;

/**
 * Open addressing long -> int map used to store A* node payloads. No boxing,
 * no allocation during the search.
 * <p>
 * Parents are stored as keys, not indexes, so a rehash never invalidates a
 * parent chain.
 */
public final class NodeTable {
    public static final long NO_PARENT = Long.MIN_VALUE;

    private long[] keys;
    private long[] parent;
    private double[] g;
    private byte[] state;
    private int size;
    private int mask;

    private static final byte OPEN = 0;
    private static final byte CLOSED = 1;

    public NodeTable(int expected) {
        int cap = 1;
        while (cap < expected * 2) {
            cap <<= 1;
        }
        keys = new long[cap];
        parent = new long[cap];
        g = new double[cap];
        state = new byte[cap];
        mask = cap - 1;
        java.util.Arrays.fill(keys, Long.MIN_VALUE);
        java.util.Arrays.fill(parent, NO_PARENT);
    }

    private static int mix(long x) {
        x ^= x >>> 33;
        x *= 0xff51afd7ed558ccdL;
        x ^= x >>> 33;
        x *= 0xc4ceb9fe1a85ec53L;
        x ^= x >>> 33;
        return (int) x;
    }

    public int find(long key) {
        int i = mix(key) & mask;
        while (true) {
            long k = keys[i];
            if (k == Long.MIN_VALUE) {
                return -1;
            }
            if (k == key) {
                return i;
            }
            i = (i + 1) & mask;
        }
    }

    /** Returns the index, creating the node if needed. */
    public int getOrInsert(long key) {
        int i = mix(key) & mask;
        while (true) {
            long k = keys[i];
            if (k == Long.MIN_VALUE) {
                keys[i] = key;
                parent[i] = NO_PARENT;
                g[i] = Double.POSITIVE_INFINITY;
                state[i] = OPEN;
                size++;
                if (size * 10 > keys.length * 7) {
                    grow();
                    return find(key);
                }
                return i;
            }
            if (k == key) {
                return i;
            }
            i = (i + 1) & mask;
        }
    }

    private void grow() {
        long[] oldKeys = keys;
        long[] oldParent = parent;
        double[] oldG = g;
        byte[] oldState = state;
        int cap = keys.length << 1;
        keys = new long[cap];
        parent = new long[cap];
        g = new double[cap];
        state = new byte[cap];
        mask = cap - 1;
        java.util.Arrays.fill(keys, Long.MIN_VALUE);
        size = 0;
        for (int i = 0; i < oldKeys.length; i++) {
            long k = oldKeys[i];
            if (k == Long.MIN_VALUE) {
                continue;
            }
            int j = mix(k) & mask;
            while (keys[j] != Long.MIN_VALUE) {
                j = (j + 1) & mask;
            }
            keys[j] = k;
            parent[j] = oldParent[i];
            g[j] = oldG[i];
            state[j] = oldState[i];
            size++;
        }
    }

    public long key(int idx) {
        return keys[idx];
    }

    public long parentKey(int idx) {
        return parent[idx];
    }

    public void setParent(int idx, long parentKey) {
        parent[idx] = parentKey;
    }

    public double g(int idx) {
        return g[idx];
    }

    public void setG(int idx, double value) {
        g[idx] = value;
    }

    public void close(int idx) {
        state[idx] = CLOSED;
    }

    public boolean isClosed(int idx) {
        return state[idx] == CLOSED;
    }

    public int size() {
        return size;
    }
}
