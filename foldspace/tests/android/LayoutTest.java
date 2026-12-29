package com.mkf.foldspace;
import static org.junit.Assert.*;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.lang.reflect.*;
import java.util.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, manifest = Config.NONE, qualifiers = "zh-rCN-w384dp-h754dp-450dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class LayoutTest {
    static java.lang.reflect.Field fld(Class<?> c, String n) throws Exception {
        Field f = c.getDeclaredField(n);
        f.setAccessible(true);
        return f;
    }
    static Object get(Object o, String n) throws Exception {
        return fld(o.getClass(), n).get(o);
    }
    static View find(View v, String s) {
        if (v instanceof TextView && s.contentEquals(((TextView) v).getText()))
            return v;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                View r = find(g.getChildAt(i), s);
                if (r != null)
                    return r;
            }
        }
        return null;
    }
    static int count(View v) {
        int n = 1;
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) n += count(g.getChildAt(i));
        }
        return n;
    }
    static void idle(long ms) {
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
                .idleFor(java.time.Duration.ofMillis(ms));
    }
    static void layout(View panel, int w, int h) {
        panel.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
        panel.layout(0, 0, w, h);
    }
    static void save(View panel, String name, int w, int h) throws Exception {
        if (!Boolean.getBoolean("foldspace.capture"))
            return;
        Bitmap bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        panel.draw(new Canvas(bmp));
        try (java.io.FileOutputStream out = new java.io.FileOutputStream(name + ".png")) {
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out);
        }
    }
    static ArrayList<AppCatalog.App> sample(int n) {
        ArrayList<AppCatalog.App> apps = new ArrayList<>();
        String[] label = {
                "哔哩哔哩", "抖音", "优酷视频", "快手", "西瓜视频", "腾讯视频", "芒果TV", "爱奇艺"};
        int[] colors = {0xffef689a, 0xff141626, 0xff378acf, 0xffff6237, 0xfffa5877, 0xff3bacdc,
                0xffeb902f, 0xff19c36c};
        for (int i = 0; i < n; i++) {
            int j = i % 8;
            String title = i < 8 ? label[j] : ("视频应用 " + (i + 1));
            Bitmap icon = Bitmap.createBitmap(144, 144, Bitmap.Config.ARGB_8888);
            Canvas g = new Canvas(icon);
            Paint p = new Paint(3);
            p.setColor(colors[j]);
            g.drawRoundRect(0, 0, 144, 144, 32, 32, p);
            p.setColor(Color.WHITE);
            p.setTextSize(76);
            p.setTextAlign(Paint.Align.CENTER);
            g.drawText(title.substring(0, 1), 72, 96, p);
            apps.add(new AppCatalog.App("example.demo" + i, title, "视频", new Intent(), icon));
        }
        return apps;
    }
    static SpacePanel make(Activity ctx, int n) throws Exception {
        fld(AppCatalog.class, "cached").set(null, sample(n));
        SpacePanel panel = new SpacePanel(ctx, new SpacePanel.Actions() {
            public void launch(AppCatalog.App app) {}
            public void setAuto(boolean enabled) {}
            public void restart() {}
            public void overlayPermission() {}
            public void shizuku() {}
            public void close() {}
        }, false);
        ctx.setContentView(panel);
        idle(300);
        return panel;
    }

    @Test
    public void gridPages() throws Exception {
        Activity ctx = Robolectric.buildActivity(Activity.class).setup().get();
        SpacePanel panel = make(ctx, 48);
        try {
            ViewGroup strip = (ViewGroup) get(panel, "gridPages");
            HorizontalScrollView pager = (HorizontalScrollView) get(panel, "gridPager");
            int w = pager.getWidth();
            System.out.println("page width=" + w + " strip width=" + strip.getWidth());
            assertTrue(w > 0);
            assertEquals(w * 12, strip.getWidth());
            for (int page : new int[] {1, 2, 3, 6, 10, 11, 5, 1, 0, 7}) {
                pager.scrollTo(w * page, 0);
                idle(100);
                System.out.println("at page " + page + " scroll=" + pager.getScrollX()
                        + " current=" + get(panel, "visibleGrid") + " views=" + count(strip));
                assertEquals(page, (int) get(panel, "visibleGrid"));
                assertTrue(strip.getChildCount() <= 3);
                View target = strip.findViewWithTag(page);
                assertNotNull(target);
                assertEquals(w * page, target.getLeft());
                assertNotNull(find(target,
                        page * 4 < 8 ? new String[] {"哔哩哔哩", "西瓜视频"}[page]
                                     : "视频应用 " + (page * 4 + 1)));
            }
            ViewGroup.LayoutParams lp = panel.getLayoutParams();
            lp.width = 1792;
            lp.height = 1920;
            panel.setLayoutParams(lp);
            idle(350);
            assertEquals(7 * pager.getWidth(), pager.getScrollX());
            lp.width = 1080;
            lp.height = 2120;
            panel.setLayoutParams(lp);
            idle(350);
            assertEquals(7 * w, pager.getScrollX());
            find(panel, "游戏").performClick();
            idle(180);
            assertNotNull(find(strip, "暂无游戏应用"));
            find(panel, "视频").performClick();
            idle(200);
            assertEquals(7, (int) get(panel, "visibleGrid"));
            assertEquals(7 * w, pager.getScrollX());
            assertNotNull(find(strip, "视频应用 29"));
            assertTrue(find(strip, "视频应用 29").getParent() instanceof GlassLayout);
            ((View) find(strip, "视频应用 29").getParent()).performClick();
            idle(400);
            assertNotNull(find(panel, "打开 Shizuku"));
            assertNull(get(panel, "host"));
            assertNull(get(panel, "gameHost"));
            assertTrue(panel.hideSettings());
            idle(300);
            assertEquals(7 * w, pager.getScrollX());
        } finally {
            panel.dispose();
        }
    }

    @Test
    public void sensors() throws Exception {
        // Robolectric creates a new Application and sensor manager per test.
        // Verify the old Activity actually unsubscribed before changing worlds.
        Object previous = fld(FoldMonitor.class, "source").get(null);
        if (previous != null) {
            assertTrue(((Collection<?>) get(previous, "subscribers")).isEmpty());
            assertFalse((boolean) get(previous, "registered"));
            fld(FoldMonitor.class, "source").set(null, null);
        }
        android.app.Application app = RuntimeEnvironment.getApplication();
        android.hardware.SensorManager sm = app.getSystemService(android.hardware.SensorManager.class);
        org.robolectric.shadows.ShadowSensorManager fake = org.robolectric.Shadows.shadowOf(sm);
        android.hardware.Sensor hinge = org.robolectric.shadows.ShadowSensor.newInstance(
                android.hardware.Sensor.TYPE_HINGE_ANGLE);
        fake.addSensor(hinge);
        int[] a = {0}, b = {0};
        FoldMonitor one = new FoldMonitor(app, (value, open, valid) -> a[0]++);
        FoldMonitor two = new FoldMonitor(app, (value, open, valid) -> b[0]++);
        try {
            one.start();
            two.start();
            assertTrue(one.available());
            assertEquals(1, fake.getListeners().size());
            android.hardware.SensorEventListener first = fake.getListeners().get(0);
            android.hardware.SensorEvent event =
                    org.robolectric.shadows.ShadowSensorManager.createSensorEvent(
                            1, android.hardware.Sensor.TYPE_HINGE_ANGLE);
            event.sensor = hinge;
            event.values[0] = 120f;
            for (int i = 0; i < 1000; i++) first.onSensorChanged(event);
            assertEquals(2, a[0]);
            assertEquals(2, b[0]);
            idle(2999);
            assertFalse(one.hovering());
            idle(1);
            assertTrue(two.hovering());
            one.stop();
            assertEquals(1, fake.getListeners().size());
            two.stop();
            assertEquals(0, fake.getListeners().size());
            two.start();
            first.onSensorChanged(event);
            idle(3100);
            assertFalse(two.hovering());
            assertTrue(Float.isNaN(two.angle()));
            fake.getListeners().get(0).onSensorChanged(event);
            idle(2900);
            event.values[0] = 140.01f;
            fake.getListeners().get(0).onSensorChanged(event);
            idle(500);
            assertFalse(two.hovering());
            event.values[0] = 140;
            fake.getListeners().get(0).onSensorChanged(event);
            idle(3000);
            assertTrue(two.hovering());
            System.out.println("PASS: one shared hinge subscription, repeated readings, 3s timer, stale "
                               + "events after sleep");
        } finally {
            one.stop();
            two.stop();
            fake.removeSensor(hinge);
        }
    }
    @Test
    public void matrix() throws Exception {
        Activity ctx = Robolectric.buildActivity(Activity.class).setup().get();
        SpacePanel panel = make(ctx, 48);
        try {
            String[] layouts = {"w384dp-h754dp-port-450dpi", "w754dp-h384dp-land-450dpi",
                    "w640dp-h692dp-port-450dpi", "w692dp-h640dp-land-450dpi",
                    "w320dp-h568dp-port-xhdpi"};
            int serial = 0;
            for (String size : layouts) {
                org.robolectric.RuntimeEnvironment.setQualifiers("zh-rCN-" + size);
                android.util.DisplayMetrics display = ctx.getResources().getDisplayMetrics();
                int w = display.widthPixels, h = display.heightPixels;
                System.out.println(size + " actual=" + w + "x" + h);
                ViewGroup.LayoutParams lp = panel.getLayoutParams();
                lp.width = w;
                lp.height = h;
                panel.setLayoutParams(lp);
                idle(150);
                layout(panel, w, h);
                idle(300);
                layout(panel, w, h);
                idle(150);
                assertEquals(w, panel.getWidth());
                assertEquals(h, panel.getHeight());
                ViewGroup footer = (ViewGroup) get(panel, "footer");
                for (int i = 0; i < footer.getChildCount(); i++) {
                    View child = footer.getChildAt(i);
                    if (child.getVisibility() != View.VISIBLE)
                        continue;
                    assertTrue(
                            size + " footer " + i + " " + child.getRight() + " > " + footer.getWidth(),
                            child.getRight() <= footer.getWidth() + 1);
                    assertTrue(child.getLeft() >= 0);
                }
                assertEquals(w, panel.getWidth());
                assertEquals(h, panel.getHeight());
                assertTrue(((View) get(panel, "top")).getBottom() <= h / 2);
                assertTrue(((View) get(panel, "bottom")).getTop() >= h / 2);
                assertTrue(((View) get(panel, "bottom")).getBottom() <= h);
                assertTrue(footer.getWidth() > 0);
                save(panel, "matrix-" + serial, w, h);
                panel.status(125, true, true);
                panel.showSettings();
                idle(400);
                layout(panel, w, h);
                idle(100);
                assertEquals(w, panel.getWidth());
                assertEquals(h, panel.getHeight());
                save(panel, "matrix-settings-" + serial, w, h);
                SettingsPanel settings=(SettingsPanel)get(panel,"settingsPanel");
                if (serial == 2 || serial == 3) {
                    assertTrue((boolean)get(settings,"wide"));
                    View action=find(settings,"打开 Shizuku");
                    int[] pos=new int[2]; action.getLocationInWindow(pos);
                    assertTrue("Action below panel",pos[1]+action.getHeight()<=h);
                }
                assertTrue(find(panel, "Root").performClick());
                idle(350);
                assertNotNull(find(panel, "授权并使用 Root"));
                assertFalse(RootAccess.selected(ctx));
                assertFalse(RootAccess.requesting());
                if (serial == 3) save(panel, "inner-root", w, h);
                panel.hideSettings();
                idle(100);
                serial++;
            }
        } finally {
            panel.dispose();
        }
    }

    @Test
    public void options() throws Exception {
        Activity ctx = Robolectric.buildActivity(Activity.class).setup().get();
        AppCatalog.prefs(ctx).edit().clear().commit();
        SpacePanel panel = make(ctx, 7);
        try {
            assertFalse(panel.simpleGlass());
            assertEquals(Boolean.TRUE, get(panel, "swipeApps"));
            panel.showSettings();
            idle(300);
            Object settings = get(panel, "settingsPanel");
            android.widget.CompoundButton swipe =
                    (android.widget.CompoundButton) get(settings, "swipeOption");
            android.widget.CompoundButton glass =
                    (android.widget.CompoundButton) get(settings, "glassOption");
            assertTrue(swipe.isChecked());
            assertFalse(glass.isChecked());
            swipe.performClick();
            glass.performClick();
            idle(100);
            assertTrue(panel.simpleGlass());
            assertEquals(Boolean.FALSE, get(panel, "swipeApps"));
            panel.hideSettings();
            panel.showSettings();
            idle(350);
            settings = get(panel, "settingsPanel");
            assertFalse(((android.widget.CompoundButton) get(settings, "swipeOption")).isChecked());
            glass = (android.widget.CompoundButton) get(settings, "glassOption");
            assertTrue(glass.isChecked());
            glass.performClick();
            idle(50);
            assertFalse(panel.simpleGlass());
            android.os.PowerManager pm = ctx.getSystemService(android.os.PowerManager.class);
            org.robolectric.shadows.ShadowPowerManager power = org.robolectric.Shadows.shadowOf(pm);
            power.setIsPowerSaveMode(true);
            ctx.sendBroadcast(new Intent(android.os.PowerManager.ACTION_POWER_SAVE_MODE_CHANGED));
            idle(100);
            assertTrue(panel.simpleGlass());
            assertFalse(glass.isChecked());
            power.setIsPowerSaveMode(false);
            ctx.sendBroadcast(new Intent(android.os.PowerManager.ACTION_POWER_SAVE_MODE_CHANGED));
            idle(100);
            assertFalse(panel.simpleGlass());
            ScrollView sv = (ScrollView) get(settings, "scroll");
            sv.fullScroll(View.FOCUS_DOWN);
            idle(300);
            save(panel, "options", panel.getWidth(), panel.getHeight());
            System.out.println("PASS: persisted controls and temporary power save override");
        } finally {
            panel.dispose();
            AppCatalog.prefs(ctx).edit().clear().commit();
        }
    }
    @Test
    public void fontScale() throws Exception {
        RuntimeEnvironment.setQualifiers("zh-rCN-w320dp-h568dp-port-xhdpi");
        RuntimeEnvironment.setFontScale(1.4f);
        Activity ctx = Robolectric.buildActivity(Activity.class).setup().get();
        SpacePanel panel = make(ctx, 8);
        try {
            save(panel, "large-home", panel.getWidth(), panel.getHeight());
            panel.showSettings();
            idle(450);
            save(panel, "large", panel.getWidth(), panel.getHeight());
            ViewGroup page = (ViewGroup) get(panel, "settingsPanel");
            for (String s : new String[] {"设置", "Root", "横屏", "授权方式", "Shizuku · 未启动"}) {
                TextView label = (TextView) find(page, s);
                assertNotNull(s, label);
                assertTrue(s, label.getWidth() >= label.getPaint().measureText(s) - 1);
                assertTrue(s, label.getHeight() >= label.getLayout().getHeight());
            }
        } finally {
            panel.dispose();
            RuntimeEnvironment.setFontScale(1f);
        }
    }
    @Test
    public void compare() throws Exception {
        Activity ctx = Robolectric.buildActivity(Activity.class).setup().get();
        String prefix = "directory";
        SpacePanel panel = make(ctx, 48);
        layout(panel, 1080, 2120);
        idle(200);
        ViewGroup pg = (ViewGroup) get(panel, "gridPages");
        ViewGroup cards = (ViewGroup) get(panel, "cards");
        View first = pg.getChildAt(0);
        View hero = cards.getChildAt(0);
        int before = count(pg);
        int regrid = 0, recard = 0;
        for (int i = 0; i < 10; i++) {
            panel.refreshRecents();
            idle(35);
            if (first != pg.getChildAt(0))
                regrid++;
            if (hero != cards.getChildAt(0))
                recard++;
            first = pg.getChildAt(0);
            hero = cards.getChildAt(0);
        }

        System.out.println(
                prefix + " gridViews=" + before + " gridRebuilt=" + regrid + " heroRebuilt=" + recard);
        assertEquals(27, before);
        assertEquals(0, regrid);
        assertEquals(0, recard);
        idle(300);
        save(panel, prefix + "-home", 1080, 2120);
        panel.status(125, true, true);
        panel.showSettings();
        idle(450);
        save(panel, prefix + "-settings", 1080, 2120);
        find(panel, "Root").performClick();
        idle(480);
        save(panel, prefix + "-root", 1080, 2120);
        panel.hideSettings();
        idle(50);
        panel.dispose();
    }

    static void tap(View target, int x, int y) {
        long down = android.os.SystemClock.uptimeMillis();
        for (int act : new int[] {0, 1}) {
            MotionEvent event = MotionEvent.obtain(down, down + act, act, x, y, 0);
            try {
                target.dispatchTouchEvent(event);
            } finally {
                event.recycle();
            }
        }
        idle(120);
    }
    @Test
    public void modalAndDisposal() throws Exception {
        Activity ctx = Robolectric.buildActivity(Activity.class).setup().get();
        SpacePanel panel = make(ctx, 4);
        int[] inputs = {0};
        ViewGroup bottom = (ViewGroup) get(panel, "bottom"), game = (ViewGroup) get(panel, "lowerApp");
        View surface = new View(ctx);
        surface.setOnTouchListener((v, event) -> {
            inputs[0]++;
            return true;
        });
        game.addView(surface, new FrameLayout.LayoutParams(-1, -1));
        idle(200);
        int x = 5, y = panel.getHeight() * 3 / 4;
        tap(panel, x, y);
        assertEquals(0, inputs[0]);
        bottom.setVisibility(View.GONE);
        idle(200);
        tap(panel, x, y);
        assertEquals(2, inputs[0]);
        panel.showSettings();
        idle(450);
        tap(panel, x, y);
        assertEquals(2, inputs[0]);
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS,
                bottom.getImportantForAccessibility());
        panel.hideSettings();
        idle(250);
        tap(panel, x, y);
        assertEquals(4, inputs[0]);
        assertEquals(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO, bottom.getImportantForAccessibility());
        int[] closed = {0};
        panel.dispose(() -> closed[0]++);
        panel.dispose(() -> closed[0]++);
        idle(100);
        assertEquals(2, closed[0]);
        assertTrue(((Collection<?>) fld(AppCatalog.class, "listeners").get(null)).isEmpty());
        assertTrue(((Collection<?>) fld(HostBinding.class, "observers").get(null)).isEmpty());
        assertTrue(((Collection<?>) fld(RootAccess.class, "panels").get(null)).isEmpty());
        System.out.println("PASS: no game taps through settings or catalog; no retained panels");
    }
    @Test
    public void switching() throws Exception {
        Activity ctx = Robolectric.buildActivity(Activity.class).setup().get();
        SpacePanel panel = make(ctx, 4);
        try {
            Method upper = SpacePanel.class.getDeclaredMethod("openUpper", AppCatalog.App.class);
            upper.setAccessible(true);
            upper.invoke(panel, sample(4).get(0));
            Method runtime = SpacePanel.class.getDeclaredMethod("showRuntime");
            runtime.setAccessible(true);
            runtime.invoke(panel);
            idle(400);
            AppHostView view = (AppHostView) get(panel, "host");
            assertNotNull(view);
            assertNull(get(panel, "gameHost"));

            fld(SpacePanel.class, "switchingUpper").set(panel, true);
            view.setAlpha(.05f);
            view.setTranslationX(180);
            panel.showSettings();
            idle(420);
            assertEquals(1, view.getAlpha(), 0.001f);
            assertEquals(0, view.getTranslationX(), 0.001f);
            assertFalse((boolean) get(panel, "switchingUpper"));
            assertSame(view, get(panel, "host"));
            panel.hideSettings();
            idle(200);
            assertTrue(find(panel, "游戏双开").performClick());
            idle(200);
            assertNotNull(find(panel, "暂无游戏应用"));
            assertSame(view, get(panel, "host"));
            assertTrue((boolean) get(panel, "pairMode"));
            ((View)get(panel, "catalogBack")).performClick();
            idle(120);
            assertFalse("Cancelling game selection must return to single mode",
                    (boolean)get(panel, "pairMode"));
            panel.backendChanged();
            idle(500);
            assertNull(get(panel, "host"));
            assertNull(get(panel, "gameHost"));
            assertFalse((boolean) get(panel, "pairMode"));
            System.out.println("PASS: cancel stale switch animation; no second app without a game");
        } finally {
            panel.dispose();
        }
    }
    @Test
    public void lastPageThenUninstall() throws Exception {
        Activity ctx = Robolectric.buildActivity(Activity.class).setup().get();
        SpacePanel panel = make(ctx, 13);
        try {
            HorizontalScrollView pager = (HorizontalScrollView) get(panel, "gridPager");
            int pageWidth = pager.getWidth();
            pager.scrollTo(3 * pageWidth, 0);
            idle(300);
            assertNotNull(find(panel, "视频应用 13"));
            for (int n : new int[] {8, 1, 0, 17}) {
                Method handler = SpacePanel.class.getDeclaredMethod("onCatalog", List.class);
                handler.setAccessible(true);
                handler.invoke(panel, sample(n));
                idle(300);
                ViewGroup strip = (ViewGroup) get(panel, "gridPages");
                int page = (int) get(panel, "visibleGrid");
                assertTrue(page < WorkspaceNative.pages(n));
                assertEquals(pageWidth * page, pager.getScrollX());
                if (n == 0)
                    assertNotNull(find(panel, "暂无视频应用"));
                else if (n == 8)
                    assertNotNull(find(panel, "西瓜视频"));
                else
                    assertNotNull(find(panel, "哔哩哔哩"));
                assertEquals(pageWidth * WorkspaceNative.pages(n), strip.getWidth());
            }
            System.out.println("PASS: catalog shrink, empty and reload");
        } finally {
            panel.dispose();
        }
    }
    // Robolectric cannot marshal a live Surface across Android processes.
    static class FixtureSurface extends Surface {
        FixtureSurface(SurfaceTexture texture) {
            super(texture);
        }
        @Override
        public boolean isValid() {
            return true;
        }
        @Override
        public void writeToParcel(android.os.Parcel out, int flags) {
            out.writeInt(123456);
        }
    }
    static class MockHost extends android.os.Binder {
        final Map<Integer, android.os.IBinder> owners = new java.util.concurrent.ConcurrentHashMap<>();
        final List<String> events = Collections.synchronizedList(new ArrayList<>());
        final int display;
        MockHost(int d) {
            display = d;
        }
        @Override
        protected boolean onTransact(
                int code, android.os.Parcel data, android.os.Parcel out, int flags) {
            data.enforceInterface(HostProtocol.TOKEN);
            if (code == HostProtocol.CREATE) {
                assertEquals(123456, data.readInt());
                assertTrue(data.readInt() > 0);
                assertTrue(data.readInt() > 0);
                assertTrue(data.readInt() > 0);
                int slot = data.readInt();
                assertEquals(display - 20, slot);
                android.os.IBinder token = data.readStrongBinder();
                assertNotNull(token);
                owners.put(display, token);
                events.add("create");
                out.writeNoException();
                out.writeInt(display);
                return true;
            }
            int id = data.readInt();
            android.os.IBinder owner = data.readStrongBinder();
            assertEquals(display, id);
            assertSame(owners.get(id), owner);
            switch (code) {
                case HostProtocol.LAUNCH:
                    Intent intent = Intent.CREATOR.createFromParcel(data);
                    assertEquals(-1, data.readInt());
                    assertEquals(0, data.readInt());
                    assertEquals(id == 20 ? 1 : 0, data.readInt());
                    events.add("launch");
                    out.writeNoException();
                    out.writeString("ok");
                    break;
                case HostProtocol.RESIZE:
                    int w = data.readInt(), h = data.readInt(), dpi = data.readInt();
                    events.add("size:" + w + "x" + h + ":" + dpi);
                    out.writeNoException();
                    break;
                case HostProtocol.TOUCH:
                    MotionEvent event = MotionEvent.CREATOR.createFromParcel(data);
                    events.add("input:" + event.getActionMasked() + ":" + Math.round(event.getX()) + ","
                            + Math.round(event.getY()));
                    event.recycle();
                    out.writeNoException();
                    out.writeInt(1);
                    break;
                case HostProtocol.RELEASE:
                    events.add("release");
                    owners.remove(id);
                    out.writeNoException();
                    out.writeString("done");
                    break;
                case HostProtocol.KEY:
                    assertEquals(KeyEvent.KEYCODE_BACK, data.readInt());
                    events.add("back");
                    out.writeNoException();
                    break;
                default:
                    throw new AssertionError("unexpected " + code);
            }
            return true;
        }
    }
    static class LogClient implements AppHostController.Listener {
        int readyId = -1, errors;
        public void ready(int id) {
            readyId = id;
        }
        public void error(String value) {
            errors++;
            System.out.println("Connection error " + value);
        }
        public void seekResult(boolean v) {}
        public void state(org.json.JSONObject o) {}
    }
    static void until(java.util.function.BooleanSupplier condition) throws Exception {
        long end = System.nanoTime() + 5000000000L;
        while (!condition.getAsBoolean() && System.nanoTime() < end) {
            idle(10);
            Thread.sleep(5);
        }
        assertTrue("callback timeout", condition.getAsBoolean());
    }
    static void send(AppHostController ctl, int action, long down, int x, int y, Matrix mat) {
        MotionEvent e = MotionEvent.obtain(down, down + 1, action, x, y, 0);
        try {
            ctl.touch(e, mat);
            assertEquals(x, e.getX(), .001);
            assertEquals(y, e.getY(), .001);
        } finally {
            e.recycle();
        }
    }
    static AppHostController bindMock(
            Activity ctx, int slot, LogClient log, MockHost mock, Surface surface) throws Exception {
        AppCatalog.App app = new AppCatalog.App(
                "example", "Demo", slot == 0 ? "视频" : "游戏", new Intent(Intent.ACTION_MAIN), null);
        AppHostController ctl = new AppHostController(ctx, app, slot, log);
        fld(AppHostController.class, "width").setInt(ctl, 1100);
        fld(AppHostController.class, "height").setInt(ctl, 800);
        fld(AppHostController.class, "density").setInt(ctl, 300);
        fld(AppHostController.class, "surface").set(ctl, surface);
        ClientNative life = (ClientNative) get(ctl, "lifecycle");
        assertEquals(ClientNative.BIND, life.prepare(true, true, false));
        ((ServiceConnection) get(ctl, "connection")).onServiceConnected(null, mock);
        return ctl;
    }
    @Test
    public void transport() throws Exception {
        Activity ctx = Robolectric.buildActivity(Activity.class).setup().get();
        LogClient top = new LogClient(), bottom = new LogClient();
        SurfaceTexture texA = new SurfaceTexture(1), texB = new SurfaceTexture(2);
        Surface sa = new FixtureSurface(texA), sb = new FixtureSurface(texB);
        MockHost a = new MockHost(20), b = new MockHost(21);
        AppHostController upper = bindMock(ctx, 0, top, a, sa), lower = bindMock(ctx, 1, bottom, b, sb);
        try {
            until(() -> top.readyId == 20 && bottom.readyId == 21);
            assertTrue(Collections.disjoint(a.owners.values(), b.owners.values()));
            Matrix mapped = new Matrix();
            mapped.setScale(2f, 3f);
            send(upper, 0, 10, 3, 7, mapped);
            send(upper, 2, 10, 5, 9, mapped);
            send(upper, 1, 10, 10, 15, mapped);
            send(lower, 0, 18, 33, 12, null);
            send(lower, 1, 18, 40, 55, null);
            until(() -> a.events.size() == 5 && b.events.size() == 4);
            assertEquals(
                    Arrays.asList("create", "launch", "input:0:6,21", "input:2:10,27", "input:1:20,45"),
                    a.events);
            assertEquals(Arrays.asList("create", "launch", "input:0:33,12", "input:1:40,55"), b.events);
            send(upper, 0, 20, 40, 13, null);
            upper.resize(1200, 800, 350);
            upper.resize(1500, 830, 360);
            upper.resize(1500, 830, 360);
            idle(40);
            send(upper, 1, 20, 40, 13, null);
            until(() -> a.events.size() >= 8);
            assertEquals("input:3:40,13", a.events.get(6));
            assertEquals("size:1500x830:360", a.events.get(7));
            int[] done = {0};
            upper.dispose(() -> done[0]++);
            upper.dispose(() -> done[0]++);
            until(() -> done[0] == 2);
            assertEquals(9, a.events.size());
            assertEquals("release", a.events.get(8));
            send(upper, 0, 27, 77, 77, null);
            lower.back();
            lower.back();
            until(() -> b.events.size() == 6);
            assertEquals("back", b.events.get(5));
            lower.dispose(() -> done[0]++);
            until(() -> done[0] == 3);
            assertEquals(9, a.events.size());
            assertTrue(b.owners.isEmpty());
            assertTrue(a.owners.isEmpty());
            assertEquals(0, top.errors + bottom.errors);
            System.out.println("PASS: mock Binder, two display identities, touch mapping, cancel on "
                               + "rotate, resize coalescing and independent releases");
        } finally {
            upper.dispose();
            lower.dispose();
            sa.release();
            sb.release();
            texA.release();
            texB.release();
        }
    }

    @Test
    public void iconRequests() throws Exception {
        Activity ctx = Robolectric.buildActivity(Activity.class).setup().get();
        SpacePanel panel = make(ctx, 1);
        try {
            android.content.pm.PackageManager pm = ctx.getPackageManager();
            org.robolectric.shadows.ShadowPackageManager fake = org.robolectric.Shadows.shadowOf(pm);
            ComponentName cn = new ComponentName("demo.video", "demo.video.Main");
            fake.addActivityIfNotPresent(cn);
            fake.addActivityIcon(cn, new android.graphics.drawable.ColorDrawable(0xff333355));
            AppCatalog.App item = new AppCatalog.App(
                    "demo.video", "视频", "视频", new Intent(Intent.ACTION_MAIN).setComponent(cn), null);
            ImageView first = new ImageView(ctx), second = new ImageView(ctx);
            assertNull(AppCatalog.icon(item, first));
            assertNull(AppCatalog.icon(item, second));
            Map<?, ?> requests = (Map<?, ?>) fld(AppCatalog.class, "requests").get(null);
            assertEquals(1, requests.size());
            until(requests::isEmpty);
            assertNotNull(first.getDrawable());
            assertNotNull(second.getDrawable());
            Bitmap result = AppCatalog.icon(item, new ImageView(ctx));
            assertNotNull(result);
            assertEquals(144, result.getWidth());
            assertEquals(0xff333355, result.getPixel(0, 0));
            android.util.LruCache<?, ?> cache =
                    (android.util.LruCache<?, ?>) fld(AppCatalog.class, "icons").get(null);
            assertEquals(24, cache.maxSize());
            assertEquals(1, cache.size());
            Method clear = AppCatalog.class.getDeclaredMethod("invalidate");
            clear.setAccessible(true);
            clear.invoke(null);
            assertEquals(0, cache.size());
            ImageView stale = new ImageView(ctx);
            assertNull(AppCatalog.icon(item, stale));
            clear.invoke(null);
            java.util.concurrent.ExecutorService io =
                    (java.util.concurrent.ExecutorService) fld(AppCatalog.class, "ICON_IO").get(null);
            io.submit(() -> {}).get(2, java.util.concurrent.TimeUnit.SECONDS);
            idle(50);
            assertEquals(0, cache.size());
            assertNull(stale.getDrawable());
            System.out.println("PASS: coalesced icon fetch, bounded cache, stale callbacks");
        } finally {
            panel.dispose();
        }
    }
    @Test
    public void allowOnlyInternalSettingsActions() throws Exception {
        Intent arbitrary = new Intent().putExtra("settings_action", "overlay");
        org.robolectric.android.controller.ActivityController<MainActivity> owner =
                Robolectric.buildActivity(MainActivity.class, arbitrary).setup();
        MainActivity activity = owner.get();
        idle(300);
        try {
            assertNull(org.robolectric.Shadows.shadowOf(activity).getNextStartedActivity());
            assertFalse(RootAccess.requesting());
            activity.onNewIntent(MainActivity.settingsIntent(activity, "overlay"));
            idle(250);
            Intent started = org.robolectric.Shadows.shadowOf(activity).getNextStartedActivity();
            assertNotNull(started);
            assertEquals(
                    android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, started.getAction());
            assertFalse(RootAccess.requesting());
            System.out.println("PASS: public intents cannot start permission requests");
        } finally {
            owner.pause().stop().destroy();
            idle(100);
        }
    }
}
