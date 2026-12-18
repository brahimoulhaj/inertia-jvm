package com.azayr.inertia;

/** HTTP header names defined by the Inertia protocol. */
public final class InertiaHeaders {

    public static final String INERTIA = "X-Inertia";
    public static final String VERSION = "X-Inertia-Version";
    public static final String LOCATION = "X-Inertia-Location";
    public static final String REDIRECT = "X-Inertia-Redirect";
    public static final String PARTIAL_COMPONENT = "X-Inertia-Partial-Component";
    public static final String PARTIAL_DATA = "X-Inertia-Partial-Data";
    public static final String PARTIAL_EXCEPT = "X-Inertia-Partial-Except";
    public static final String RESET = "X-Inertia-Reset";
    public static final String ERROR_BAG = "X-Inertia-Error-Bag";
    public static final String EXCEPT_ONCE_PROPS = "X-Inertia-Except-Once-Props";
    public static final String INFINITE_SCROLL_MERGE_INTENT = "X-Inertia-Infinite-Scroll-Merge-Intent";
    public static final String PRECOGNITION = "Precognition";
    public static final String PRECOGNITION_VALIDATE_ONLY = "Precognition-Validate-Only";
    public static final String PRECOGNITION_SUCCESS = "Precognition-Success";
    public static final String DEVTOOLS_ID = "X-Inertia-Devtools-Id";
    public static final String DEVTOOLS_BASE_PATH = "X-Inertia-Devtools-Base-Path";
    public static final String DEVTOOLS_TAB = "X-Inertia-Devtools-Tab";
    public static final String DEVTOOLS_VISIT = "X-Inertia-Devtools-Visit";
    public static final String DEVTOOLS_PARENT = "X-Inertia-Devtools-Parent";
    public static final String DEVTOOLS_PARENT_OUT = "X-Inertia-Devtools-Parent-Out";
    public static final String DEVTOOLS_DEFERRED = "X-Inertia-Devtools-Deferred";
    public static final String DEVTOOLS_POLL = "X-Inertia-Devtools-Poll";

    private InertiaHeaders() {
    }
}
