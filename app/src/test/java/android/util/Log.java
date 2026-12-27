package android.util;
/** Versión mínima sólo para pruebas en la computadora. */
public final class Log {
    public static int d(String t, String m) { return 0; } public static int d(String t, String m, Throwable e) { return 0; }
    public static int i(String t, String m) { return 0; } public static int i(String t, String m, Throwable e) { return 0; }
    public static int w(String t, String m) { System.err.println("W/" + t + ": " + m); return 0; } public static int w(String t, String m, Throwable e) { System.err.println("W/" + t + ": " + m + " " + e); return 0; }
    public static int e(String t, String m) { System.err.println("E/" + t + ": " + m); return 0; } public static int e(String t, String m, Throwable e) { System.err.println("E/" + t + ": " + m + " " + e); return 0; }
    public static int v(String t, String m) { return 0; }
    public static String getStackTraceString(Throwable e) { return String.valueOf(e); }
    public static boolean isLoggable(String t, int l) { return false; }
}
