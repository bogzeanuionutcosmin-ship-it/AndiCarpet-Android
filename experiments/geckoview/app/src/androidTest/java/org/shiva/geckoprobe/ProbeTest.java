package org.shiva.geckoprobe;

import android.os.SystemClock;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public final class ProbeTest {
    private static ProbeActivity.Tab open(ActivityScenario<ProbeActivity> scenario,
            boolean privateMode, String path) {
        AtomicReference<ProbeActivity.Tab> ref = new AtomicReference<>();
        scenario.onActivity(activity -> {
            ProbeActivity.Tab tab = activity.newTab(privateMode);
            ref.set(tab);
            activity.navigate(tab, path);
        });
        return ref.get();
    }

    private static void waitFor(String label, BooleanSupplier condition) {
        long end = SystemClock.elapsedRealtime() + 45000;
        while (SystemClock.elapsedRealtime() < end) {
            if (condition.getAsBoolean()) return;
            SystemClock.sleep(150);
        }
        fail("Timed out: " + label);
    }

    private static void expectPage(ProbeActivity.Tab tab, String path, String title) {
        waitFor("Page " + path + " with title " + title, () ->
            tab.pageSuccess && title.equals(tab.title) &&
            (ProbeActivity.ORIGIN + path).equals(tab.location));
    }

    @Test public void testSessionIsolation() throws Exception {
        try (FixtureServer fixture = new FixtureServer();
             ActivityScenario<ProbeActivity> scenario = ActivityScenario.launch(ProbeActivity.class)) {
            ProbeActivity.Tab first = open(scenario, false, "/account");
            expectPage(first, "/account", "SIGNED_OUT");

            scenario.onActivity(a -> a.navigate(first, "/login"));
            expectPage(first, "/account", "SIGNED_IN");

            ProbeActivity.Tab second = open(scenario, false, "/account");
            expectPage(second, "/account", "SIGNED_IN");

            ProbeActivity.Tab privateTab = open(scenario, true, "/account");
            expectPage(privateTab, "/account", "SIGNED_OUT");

            scenario.onActivity(a -> {
                a.select(first);
                a.navigate(first, "/account");
            });
            expectPage(first, "/account", "SIGNED_IN");
        }
        // Allow the browser's persistent cookie store to flush after closing sessions.
        SystemClock.sleep(10000);
    }

    /** CI invokes separately after force-stopping the target app without clearing storage. */
    @Test public void testAfterProcessRestart() throws Exception {
        try (FixtureServer fixture = new FixtureServer();
             ActivityScenario<ProbeActivity> scenario = ActivityScenario.launch(ProbeActivity.class)) {
            ProbeActivity.Tab regular = open(scenario, false, "/account");
            expectPage(regular, "/account", "SIGNED_IN");
            ProbeActivity.Tab privateTab = open(scenario, true, "/account");
            expectPage(privateTab, "/account", "SIGNED_OUT");
        }
    }

    @Test public void testMediaMetadata() throws Exception {
        try (FixtureServer fixture = new FixtureServer();
             ActivityScenario<ProbeActivity> scenario = ActivityScenario.launch(ProbeActivity.class)) {
            AtomicReference<ProbeActivity> activity = new AtomicReference<>();
            scenario.onActivity(activity::set);
            waitFor("Built-in extension ready", () ->
                activity.get().extensionReady || activity.get().extensionError != null);
            assertNull(activity.get().extensionError);
            ProbeActivity.Tab second = open(scenario, false, "/account");
            ProbeActivity.Tab first = open(scenario, false, "/media");
            expectPage(first, "/media", "MEDIA");
            waitFor("Highest declared variant before playback", () -> first.maxHeight == 2160);
            assertEquals(2160, first.maxHeight);
            assertEquals(0, second.maxHeight);
        }
    }

}
