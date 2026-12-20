package com.kotokey.ime;

/**
 * Whether the field being typed in lets KotoKey remember anything. Passwords never do, and
 * neither do fields whose app asks keyboards not to learn (incognito browser tabs and the like,
 * {@code IME_FLAG_NO_PERSONALIZED_LEARNING}). Every store of typed words checks this, so a new
 * caller can't forget to.
 */
final class TypingPrivacy {
    private static volatile boolean paused;

    /** Set by the keyboard for each field it starts typing in. */
    static void setPaused(boolean noLearning) { paused = noLearning; }

    /** False while typing in a password or no-learning field: save nothing about the text. */
    static boolean mayLearn() { return !paused; }

    private TypingPrivacy() {}
}
