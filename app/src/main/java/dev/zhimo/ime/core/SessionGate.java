package dev.zhimo.ime.core;

/** Main-thread-owned generation. Every edit, focus change and privacy change invalidates work. */
public final class SessionGate {
    private volatile long revision;
    public long advance() { return ++revision; }
    public long current() { return revision; }
    public boolean accepts(long ticket) { return ticket == revision; }
}
