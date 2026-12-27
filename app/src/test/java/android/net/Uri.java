package android.net;
import java.io.File;
import java.util.List;
import java.util.ArrayList;
/** Versión mínima sólo para pruebas en la computadora (lo que usan DataSpec, FileDataSource y la caché). */
public abstract class Uri implements Comparable<Uri> {
    public static final Uri EMPTY = parse("");
    public static Uri parse(String s) { return new Simple(s); }
    public static Uri fromFile(File f) { return new Simple("file://" + f.getAbsolutePath()); }
    public abstract String getScheme();
    public abstract String getPath();
    public abstract String getLastPathSegment();
    public abstract List<String> getPathSegments();
    public abstract String getHost();
    public abstract String getAuthority();
    public abstract String getQuery();
    public abstract String getFragment();
    public String getQueryParameter(String k) { return null; }
    public boolean isHierarchical() { return true; }
    public boolean isOpaque() { return false; }
    public boolean isRelative() { return getScheme() == null; }
    public boolean isAbsolute() { return !isRelative(); }
    public int compareTo(Uri o) { return toString().compareTo(o.toString()); }
    public boolean equals(Object o) { return o instanceof Uri && toString().equals(o.toString()); }
    public int hashCode() { return toString().hashCode(); }

    private static final class Simple extends Uri {
        private final String s; private final java.net.URI u;
        Simple(String s) { this.s = s; java.net.URI x; try { x = new java.net.URI(s); } catch (Exception e) { x = null; } u = x; }
        public String getScheme() { return u == null ? null : u.getScheme(); }
        public String getPath() { return u == null ? null : u.getPath(); }
        public String getHost() { return u == null ? null : u.getHost(); }
        public String getAuthority() { return u == null ? null : u.getAuthority(); }
        public String getQuery() { return u == null ? null : u.getQuery(); }
        public String getFragment() { return u == null ? null : u.getFragment(); }
        public List<String> getPathSegments() { List<String> r = new ArrayList<>(); String p = getPath(); if (p != null) for (String x : p.split("/")) if (!x.isEmpty()) r.add(x); return r; }
        public String getLastPathSegment() { List<String> r = getPathSegments(); return r.isEmpty() ? null : r.get(r.size() - 1); }
        public String toString() { return s; }
    }
}
