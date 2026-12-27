package android.os;
/** Versión mínima sólo para pruebas en la computadora (SimpleCache la usa al iniciar). */
public class ConditionVariable {
    private boolean opened;
    public ConditionVariable() {}
    public ConditionVariable(boolean state) { opened = state; }
    public synchronized void open() { opened = true; notifyAll(); }
    public synchronized void close() { opened = false; }
    public synchronized void block() { while (!opened) { try { wait(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); return; } } }
    public synchronized boolean block(long timeoutMs) { long end = System.currentTimeMillis() + timeoutMs; while (!opened) { long left = end - System.currentTimeMillis(); if (left <= 0) return false; try { wait(left); } catch (InterruptedException e) { Thread.currentThread().interrupt(); return opened; } } return true; }
}
