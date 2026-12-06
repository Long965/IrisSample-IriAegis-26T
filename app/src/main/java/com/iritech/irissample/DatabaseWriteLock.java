package com.iritech.irissample;

/**
 * Serializes local writers with backup/restore and database replacement.
 * Lock order: sync scheduler (when needed), this monitor, face registration, SQLite transaction.
 * Network requests must never hold this monitor.
 */
public final class DatabaseWriteLock {
    private DatabaseWriteLock() { }
}
