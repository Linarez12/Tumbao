package android.util;
import java.util.TreeMap;
import java.util.ArrayList;
/** Versión mínima sólo para pruebas en la computadora. */
public class SparseBooleanArray implements Cloneable {
    private final TreeMap<Integer, Boolean> m = new TreeMap<>();
    public SparseBooleanArray() {} public SparseBooleanArray(int cap) {}
    public boolean get(int k) { return get(k, false); } public boolean get(int k, boolean d) { Boolean v = m.get(k); return v == null ? d : v; }
    public void put(int k, boolean v) { m.put(k, v); } public void append(int k, boolean v) { m.put(k, v); }
    public void delete(int k) { m.remove(k); } public int size() { return m.size(); } public void clear() { m.clear(); }
    public int keyAt(int i) { return new ArrayList<>(m.keySet()).get(i); }
    public boolean valueAt(int i) { return new ArrayList<>(m.values()).get(i); }
    public int indexOfKey(int k) { return new ArrayList<>(m.keySet()).indexOf(k); }
}
