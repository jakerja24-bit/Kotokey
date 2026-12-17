package com.kotokey.ime;

/** Result of an on-device Smart mode request, delivered on the main thread. */
public interface SmartCallback {
    void onResult(String text);
    void onError(String message);
    /** False once the answer is no longer needed (you kept typing): the request is then skipped. */
    default boolean wanted() { return true; }

    /** Model availability, one of the {@code SmartModel} status constants. */
    interface Status { void onStatus(int status); }

    /** Download progress: {@code done} is true once finished (then {@code error} may be set). */
    interface Download { void onProgress(long bytes, long total, boolean done, String error); }
}
