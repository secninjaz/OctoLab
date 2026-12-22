package com.gl4a.utils;

import android.content.Context;
import android.content.ContextWrapper;

import com.gl4a.Gl4Application;
import com.gl4a.ServiceFactory;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;

import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/**
 * A project's ID is kept per account and server (#392): the file view's Delete and
 * reactions rely on it, and the same path on another account or server is another project.
 * Lookups for the same account are answered from it as before.
 */
@RunWith(RobolectricTestRunner.class)
public class ProjectIdCacheTest {
    @Before
    public void setUp() throws Exception {
        Gl4Application app = new Gl4Application() {
            @Override public String getInstanceUrlForLogin(String login) {
                return "b".equals(login) ? "https://other.example.org"
                        : "https://gitlab.example.org";
            }
        };
        java.lang.reflect.Method attach =
                ContextWrapper.class.getDeclaredMethod("attachBaseContext", Context.class);
        attach.setAccessible(true);
        attach.invoke(app, RuntimeEnvironment.getApplication());
        setAppInstance(app);
    }

    @After
    public void tearDown() throws Exception {
        AccountScope.clear();
        cache().clear();
        setAppInstance(null);
    }

    private static void setAppInstance(Gl4Application app) throws Exception {
        java.lang.reflect.Field instance = Gl4Application.class.getDeclaredField("sInstance");
        instance.setAccessible(true);
        instance.set(null, app);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Long> cache() throws Exception {
        java.lang.reflect.Field field = SingleFactory.class.getDeclaredField("sProjectIdCache");
        field.setAccessible(true);
        return (Map<String, Long>) field.get(null);
    }

    @Test
    public void keptPerAccount_sameAccountAnsweredFromIt() throws Exception {
        AccountScope.set("a");
        String scopeA = ServiceFactory.scopeKey();
        cache().put(SingleFactory.projectIdKey(scopeA, "group", "project"), 42L);
        // The same account: from what's kept, no request
        assertEquals(42L, (long) SingleFactory.getProjectId("group", "project").blockingGet());

        // Another account on another server: not that project's ID
        AccountScope.set("b");
        String scopeB = ServiceFactory.scopeKey();
        assertFalse(scopeA.equals(scopeB));
        assertFalse(SingleFactory.hasProjectId(scopeB, "group", "project"));
        assertTrue(SingleFactory.hasProjectId(scopeA, "group", "project"));
    }
}
