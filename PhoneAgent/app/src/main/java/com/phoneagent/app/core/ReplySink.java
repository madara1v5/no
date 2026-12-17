package com.phoneagent.app.core;

/** Where the auto-reply mode reports what it did (the engine implements it). */
public interface ReplySink {
    /** The customer notes store used by remember_customer and recall_customer. */
    CustomerStore customers();

    /** A conversation was handed to the owner. */
    void flag(String customer, String summary);

    /** A reply was actually sent to the customer. */
    void sent(String customer, String text);
}
