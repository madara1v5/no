package com.phoneagent.app.core;

/** Short notes kept per customer for the auto-reply mode. Implementations must be thread-safe. */
public interface CustomerStore {
    /** The saved notes about a customer, one "[yyyy-MM-dd HH:mm] text" line each; "" when unknown. */
    String recall(String customer);

    /** Appends a note about a customer. */
    void remember(String customer, String note);

    /** Number of customers that have notes. */
    int count();
}
