package android.util;
import java.util.TreeMap;
import java.util.ArrayList;
/** Versión mínima sólo para pruebas en la computadora. */
public class SparseArray<E> implements Cloneable {
    private final TreeMap<Integer, E> m = new TreeMap<>();
    public SparseArray() {} public SparseArray(int cap) {}
    public E get(int k) { return m.get(k); } public E get(int k, E d) { E v = m.get(k); return v == null ? d : v; }
    public void put(int k, E v) { m.put(k, v); } public void append(int k, E v) { m.put(k, v); }
    public void remove(int k) { m.remove(k); } public void delete(int k) { m.remove(k); }
    public int size() { return m.size(); } public void clear() { m.clear(); }
    public int keyAt(int i) { return new ArrayList<>(m.keySet()).get(i); }
    public E valueAt(int i) { return new ArrayList<>(m.values()).get(i); }
    public int indexOfKey(int k) { return new ArrayList<>(m.keySet()).indexOf(k); }
    public boolean contains(int k) { return m.containsKey(k); }
}
