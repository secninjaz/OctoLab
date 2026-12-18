package com.gl4a.utils;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.concurrent.atomic.AtomicReference;

import io.reactivex.Single;
import io.reactivex.plugins.RxJavaPlugins;
import io.reactivex.schedulers.Schedulers;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** Work keeps the account it was started as (#378). Plain JUnit with RxJava, no Android. */
public class AccountScopeTest {
    private final AtomicReference<String> mActive = new AtomicReference<>("dev");

    @Before
    public void setUp() {
        AccountScope.setActive(mActive::get);
        RxJavaPlugins.setScheduleHandler(AccountScope::wrap);
    }

    @After
    public void tearDown() {
        RxJavaPlugins.reset();
        AccountScope.clear();
    }

    @Test
    public void noScope__activeAccount() {
        assertEquals("dev", AccountScope.current());
        mActive.set("other");
        assertEquals("other", AccountScope.current());
    }

    @Test
    public void run__scopedThenRestored() {
        AccountScope.run("screen", () -> assertEquals("screen", AccountScope.current()));
        assertEquals("dev", AccountScope.current());
    }

    @Test
    public void laterStepOnAnotherThread__keepsTheAccountItStartedAs() {
        // Started while "dev" is active; another account becomes active before the late step
        String late = Single.fromCallable(() -> {
                    mActive.set("other");
                    return 1;
                })
                .subscribeOn(Schedulers.io())
                .flatMap(x -> Single.fromCallable(AccountScope::current)
                        .subscribeOn(Schedulers.computation()))
                .blockingGet();
        assertEquals("dev", late);
    }

    @Test
    public void startedAsAScreen__itsAccountWhateverIsActive() {
        String seen = AccountScope.as("screen",
                Single.fromCallable(AccountScope::current).subscribeOn(Schedulers.io()))
                .blockingGet();
        assertEquals("screen", seen);
    }

    @Test
    public void none__recognised() {
        assertTrue(AccountScope.isNone(AccountScope.NONE));
        assertFalse(AccountScope.isNone("dev"));
        assertFalse(AccountScope.isNone(null));
    }
}
