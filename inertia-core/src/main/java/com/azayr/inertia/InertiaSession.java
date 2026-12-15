package com.azayr.inertia;

/**
 * Storage that survives a redirect, usually the HTTP session. Values written by the library are
 * JDK collections, so they are serializable as long as the application's flash values are.
 */
public interface InertiaSession {

    /** The stored value, or {@code null}. Must not create a session. */
    Object get(String key);

    void put(String key, Object value);

    void remove(String key);
}
