package com.gl4a.utils;

import androidx.annotation.Nullable;

/**
 * Which account a request is made as (#378): the account of the screen that started the work
 * it belongs to, not whichever account is active by the time a later step runs.
 * <p>
 * Work started on the main thread is the active account's, which is the shown screen's (each
 * screen makes its account the active one while it's shown, {@link ScreenAccount}). Every task
 * RxJava schedules from there takes that account along ({@link #wrap}, installed as RxJava's
 * schedule handler), so a later page, a step inside a flatMap or a query in a loop on another
 * thread is still made as the account the work began with, also after another account became
 * active. The services read it when they're made (ServiceFactory). A loader can also start
 * its work as a given screen's account ({@link #run}). Plain Java, no Android.
 */
public final class AccountScope {
    private AccountScope() {
    }

    /**
     * Stands for a screen whose account is gone (signed out, or its key now on another
     * server): nothing is sent for it (#378).
     */
    public static final String NONE = "\u0000no-account";

    /** The account of the work running on this thread, if it was started as one. */
    private static final ThreadLocal<String> CURRENT = new ThreadLocal<>();

    /** The active account, for work started as no account in particular. */
    public interface Active {
        @Nullable
        String login();
    }

    private static volatile Active sActive = () -> null;

    /** Where the active account is read (the app at its start). */
    public static void setActive(Active active) {
        sActive = active;
    }

    /** The account work on this thread is made as: the one it began with, else the active. */
    @Nullable
    public static String current() {
        String login = CURRENT.get();
        return login != null ? login : sActive.login();
    }

    /** Whether work on this thread belongs to a screen whose account is gone. */
    public static boolean isNone(@Nullable String login) {
        return NONE.equals(login);
    }

    /** Runs {@code work} as {@code login}'s, on this thread, and what it schedules too. */
    public static void run(@Nullable String login, Runnable work) {
        String previous = CURRENT.get();
        CURRENT.set(login);
        try {
            work.run();
        } finally {
            if (previous != null) {
                CURRENT.set(previous);
            } else {
                CURRENT.remove();
            }
        }
    }

    /** Sets this thread's account until {@link #clear}, e.g. for the rest of a screen's start. */
    public static void set(@Nullable String login) {
        CURRENT.set(login);
    }

    public static void clear() {
        CURRENT.remove();
    }

    /**
     * {@code upstream} started as {@code login}'s: what it makes and schedules while it's
     * subscribed to is made as that account, whichever is active (a screen's loads).
     */
    public static <T> io.reactivex.Single<T> as(@Nullable String login,
            io.reactivex.Single<T> upstream) {
        return io.reactivex.Single.wrap(
                observer -> run(login, () -> upstream.subscribe(observer)));
    }

    /** {@code task} to run as the account current where it's scheduled (RxJava's handler). */
    public static Runnable wrap(Runnable task) {
        String login = current();
        return () -> run(login, task);
    }
}
