package top.niunaijun.blackbox.fake.delegate;

import android.app.Activity;
import android.app.Application;
import android.app.Instrumentation;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.os.Bundle;
import android.os.Build;
import android.os.PersistableBundle;
import android.text.TextUtils;
import android.util.Log;

import java.lang.reflect.Field;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import black.android.app.BRActivity;
import black.android.app.BRActivityThread;
import black.android.app.BRContextImpl;
import black.android.app.BRContextImplKitkat;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.app.BActivityThread;
import top.niunaijun.blackbox.fake.hook.HookManager;
import top.niunaijun.blackbox.fake.hook.IInjectHook;
import top.niunaijun.blackbox.fake.service.HCallbackProxy;
import top.niunaijun.blackbox.fake.service.IActivityClientProxy;
import top.niunaijun.blackbox.fake.view.SafeResources;
import top.niunaijun.blackbox.utils.HackAppUtils;
import top.niunaijun.blackbox.utils.compat.ActivityCompat;
import top.niunaijun.blackbox.utils.compat.ActivityManagerCompat;
import top.niunaijun.blackbox.utils.compat.ContextCompat;

public final class AppInstrumentation extends BaseInstrumentationDelegate implements IInjectHook {

    private static final String TAG = AppInstrumentation.class.getSimpleName();
    private static final Set<String> sForcePlainApplicationPackages = ConcurrentHashMap.newKeySet();

    private static AppInstrumentation sAppInstrumentation;

    public static AppInstrumentation get() {
        if (sAppInstrumentation == null) {
            synchronized (AppInstrumentation.class) {
                if (sAppInstrumentation == null) {
                    sAppInstrumentation = new AppInstrumentation();
                }
            }
        }
        return sAppInstrumentation;
    }

    public AppInstrumentation() {
    }

    @Override
    public void injectHook() {
        try {
            Instrumentation mInstrumentation = getCurrInstrumentation();
            if (mInstrumentation == this || checkInstrumentation(mInstrumentation))
                return;
            mBaseInstrumentation = (Instrumentation) mInstrumentation;
            BRActivityThread.get(BlackBoxCore.mainThread())._set_mInstrumentation(this);
        } catch (Exception e) {
            e.printStackTrace();
        }
    }

    private Instrumentation getCurrInstrumentation() {
        Object currentActivityThread = BlackBoxCore.mainThread();
        return BRActivityThread.get(currentActivityThread).mInstrumentation();
    }

    @Override
    public boolean isBadEnv() {
        return !checkInstrumentation(getCurrInstrumentation());
    }

    private boolean checkInstrumentation(Instrumentation instrumentation) {
        if (instrumentation instanceof AppInstrumentation) {
            return true;
        }
        Class<?> clazz = instrumentation.getClass();
        if (Instrumentation.class.equals(clazz)) {
            return false;
        }
        do {
            assert clazz != null;
            Field[] fields = clazz.getDeclaredFields();
            for (Field field : fields) {
                if (Instrumentation.class.isAssignableFrom(field.getType())) {
                    field.setAccessible(true);
                    try {
                        Object obj = field.get(instrumentation);
                        if ((obj instanceof AppInstrumentation)) {
                            return true;
                        }
                    } catch (Exception e) {
                        return false;
                    }
                }
            }
            clazz = clazz.getSuperclass();
        } while (!Instrumentation.class.equals(clazz));
        return false;
    }

    private void checkHCallback() {
        HookManager.get().checkEnv(HCallbackProxy.class);
    }

    private void checkActivity(Activity activity) {
        Log.d(TAG, "callActivityOnCreate: " + activity.getClass().getName());
        HackAppUtils.enableQQLogOutput(activity.getPackageName(), activity.getClassLoader());
        checkHCallback();
        HookManager.get().checkEnv(IActivityClientProxy.class);
        ActivityInfo info = BRActivity.get(activity).mActivityInfo();
        ContextCompat.fix(activity);
        forceActivityContextPackage(activity);
        logActivityDataPath(activity);
        ensureActivityResourceContext(activity);
        ActivityCompat.fix(activity);
        int themeRes = info.getThemeResource();
        if (themeRes != 0) {
            applyThemePublic(activity, themeRes);
        }
        ensureAppCompatTheme(activity, themeRes);
    }

    private static void applyThemePublic(Activity activity, int themeRes) {
        try {
            resetActivityTheme(activity);
            activity.setTheme(themeRes);
            Resources.Theme fresh = activity.getResources().newTheme();
            fresh.applyStyle(themeRes, true);
            activity.getTheme().setTo(fresh);
        } catch (Throwable t) {
            Log.e(TAG, "applyThemePublic failed for theme=" + themeRes, t);
        }
    }

    private static void resetActivityTheme(Activity activity) {
        try {
            Class<?> ctw = android.view.ContextThemeWrapper.class;
            java.lang.reflect.Field fTheme = ctw.getDeclaredField("mTheme");
            fTheme.setAccessible(true);
            fTheme.set(activity, null);
            java.lang.reflect.Field fRes = ctw.getDeclaredField("mThemeResource");
            fRes.setAccessible(true);
            fRes.setInt(activity, 0);
        } catch (Throwable ignored) {}
    }

    private static void ensureAppCompatTheme(Activity activity, int currentTheme) {
        try {
            Resources res = activity.getResources();
            String pkg = activity.getApplicationInfo() != null
                    ? activity.getApplicationInfo().packageName : activity.getPackageName();
            ClassLoader cl = activity.getClass().getClassLoader();
            int wab = res.getIdentifier("windowActionBar", "attr", pkg);
            if (wab == 0 && cl != null) {
                try {
                    Class<?> attrCls = cl.loadClass("androidx.appcompat.R$attr");
                    wab = attrCls.getField("windowActionBar").getInt(null);
                } catch (Throwable ignored) {}
            }
            if (wab == 0) {
                Log.e(TAG, "ensureAppCompatTheme: wab=0 for " + activity.getClass().getName() + " pkg=" + pkg);
                return;
            }
            android.content.res.TypedArray ta = activity.obtainStyledAttributes(new int[]{wab});
            boolean has = ta.hasValue(0);
            ta.recycle();
            if (has) return;
            Log.e(TAG, "ensureAppCompatTheme: missing windowActionBar for " + activity.getClass().getName()
                    + " pkg=" + pkg + " currentTheme=" + currentTheme);
            String[] names = {
                "Theme_AppCompat_DayNight_NoActionBar",
                "Theme_AppCompat_Light_DarkActionBar",
                "Theme_AppCompat_Light",
                "Theme_AppCompat"
            };
            if (cl != null) {
                try {
                    Class<?> styleCls = cl.loadClass("androidx.appcompat.R$style");
                    for (String n : names) {
                        try {
                            int id = styleCls.getField(n).getInt(null);
                            if (id != 0) {
                                applyThemePublic(activity, id);
                                Log.e(TAG, "ensureAppCompatTheme: applied R$style." + n + " (" + id + ")");
                                return;
                            }
                        } catch (Throwable ignored) {}
                    }
                } catch (Throwable ignored) {}
            }
            for (String n : new String[]{"Theme.AppCompat.DayNight.NoActionBar", "Theme.AppCompat.Light.DarkActionBar", "Theme.AppCompat"}) {
                int id = res.getIdentifier(n, "style", pkg);
                if (id != 0) {
                    applyThemePublic(activity, id);
                    Log.e(TAG, "ensureAppCompatTheme: applied " + n + " (" + id + ")");
                    return;
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "ensureAppCompatTheme failed", t);
        }
    }

    private void logActivityDataPath(Activity activity) {
        try {
            ApplicationInfo appInfo = activity.getApplicationInfo();
            String expectedFilesDir = appInfo == null || TextUtils.isEmpty(appInfo.dataDir)
                    ? "<missing>"
                    : new java.io.File(appInfo.dataDir, "files").getAbsolutePath();
            String actualFilesDir = activity.getFilesDir() == null
                    ? "<null>"
                    : activity.getFilesDir().getAbsolutePath();
            Log.i(TAG, "Activity data path package=" + activity.getPackageName()
                    + " actualFilesDir=" + actualFilesDir
                    + " expectedFilesDir=" + expectedFilesDir);
        } catch (Throwable error) {
            Log.w(TAG, "Could not inspect activity data path for " + activity.getClass().getName(), error);
        }
    }

    private void forceActivityContextPackage(Activity activity) {
        if (activity == null) {
            return;
        }

        String pkg = activity.getPackageName();
        if (pkg == null || pkg.length() == 0) {
            return;
        }

        Context context = activity;
        int deep = 0;
        while (context instanceof ContextWrapper && deep++ < 10) {
            Context base = ((ContextWrapper) context).getBaseContext();
            if (base == null || base == context) {
                break;
            }
            context = base;
        }

        try {
            BRContextImpl.get(context)._set_mBasePackageName(pkg);
        } catch (Throwable ignored) {
        }
        try {
            BRContextImplKitkat.get(context)._set_mOpPackageName(pkg);
        } catch (Throwable ignored) {
        }
    }

    private void ensureActivityResourceContext(Activity activity) {
        if (activity == null) {
            return;
        }

        ApplicationInfo appInfo;
        try {
            appInfo = activity.getApplicationInfo();
        } catch (Throwable ignored) {
            return;
        }

        String pkg = activity.getPackageName();
        if (TextUtils.isEmpty(pkg)) {
            return;
        }

        if (appInfo != null && appInfo.labelRes != 0) {
            try {
                Resources currentRes = activity.getResources();
                String resPkg = currentRes.getResourcePackageName(appInfo.labelRes);
                if (pkg.equals(resPkg)) {
                    return;
                }
            } catch (Throwable ignored) {
            }
        }

        boolean safeFallbackPkg = sForcePlainApplicationPackages.contains(pkg);
        if (safeFallbackPkg) {
            try {
                Resources safeRes = SafeResources.wrap(activity.getResources());
                forceResourcesOnContextChain(activity, safeRes);
            } catch (Throwable ignored) {
            }
        }

        try {
            Application app = activity.getApplication();
            Resources appRes = app != null ? app.getResources() : null;
            if (appRes != null) {
                if (forceResourcesOnContextChain(activity, appRes)) {
                    Log.w(TAG, "Synced activity resources from Application for pkg=" + pkg);
                }
                return;
            }
        } catch (Throwable ignored) {
        }

        try {
            Context packageContext = activity.createPackageContext(pkg,
                    Context.CONTEXT_INCLUDE_CODE | Context.CONTEXT_IGNORE_SECURITY);
            Resources packageRes = packageContext.getResources();
            packageRes.getText(appInfo.labelRes);

            if (safeFallbackPkg) {
                packageRes = SafeResources.wrap(packageRes);
            }

            boolean patched = forceResourcesOnContextChain(activity, packageRes);
            if (patched) {
                Log.w(TAG, "Auto-repaired resource context for pkg=" + pkg + " activity=" + activity.getClass().getName());
            }
        } catch (PackageManager.NameNotFoundException ignored) {
        } catch (Throwable t) {
            Log.w(TAG, "Failed to auto-repair resource context for " + pkg, t);
        }
    }

    private static boolean forceResourcesOnContextChain(Context context, Resources resources) {
        boolean changed = false;
        Context cursor = context;
        int deep = 0;
        while (cursor != null && deep++ < 12) {
            changed |= setFieldIfPresent(cursor, "mResources", resources);
            // Force theme recreation to bind against new Resources implementation.
            changed |= setFieldIfPresent(cursor, "mTheme", null);

            if (cursor instanceof ContextWrapper) {
                Context base = ((ContextWrapper) cursor).getBaseContext();
                if (base == null || base == cursor) {
                    break;
                }
                cursor = base;
            } else {
                break;
            }
        }
        return changed;
    }

    private static boolean setFieldIfPresent(Object target, String fieldName, Object value) {
        if (target == null) {
            return false;
        }

        Class<?> c = target.getClass();
        while (c != null) {
            try {
                Field f = c.getDeclaredField(fieldName);
                f.setAccessible(true);
                f.set(target, value);
                return true;
            } catch (NoSuchFieldException ignored) {
                c = c.getSuperclass();
            } catch (Throwable ignored) {
                return false;
            }
        }
        return false;
    }

    @Override
    public Application newApplication(ClassLoader cl, String className, Context context) throws InstantiationException, IllegalAccessException, ClassNotFoundException {
        Context safeContext = ensureNonNullApplicationContext(context);
        ContextCompat.fix(safeContext);
        String packageName = resolvePackageName(safeContext);

        if (shouldUsePlainApplicationDirectly(packageName, className)) {
            return createPlainApplication(cl, safeContext, packageName, className, "cached-failure-policy", null);
        }

        try {
            return super.newApplication(cl, className, safeContext);
        } catch (Throwable t) {
            if (shouldFallbackToPlainApplication(className, safeContext, t)
                    && !Application.class.getName().equals(className)) {
                if (!TextUtils.isEmpty(packageName)) {
                    sForcePlainApplicationPackages.add(packageName);
                }
                return createPlainApplication(cl, safeContext, packageName, className, "auto-detected-init-failure", t);
            }

            if (t instanceof ClassNotFoundException) {
                throw (ClassNotFoundException) t;
            }
            if (t instanceof InstantiationException) {
                throw (InstantiationException) t;
            }
            if (t instanceof IllegalAccessException) {
                throw (IllegalAccessException) t;
            }
            if (t instanceof RuntimeException) {
                throw (RuntimeException) t;
            }
            throw new RuntimeException(t);
        }
    }

    private static Application createPlainApplication(
            ClassLoader cl,
            Context context,
            String packageName,
            String originalClassName,
            String reason,
            Throwable error
    ) throws InstantiationException, IllegalAccessException, ClassNotFoundException {
        if (error != null) {
            Log.w(TAG, "Application init failed for package=" + packageName
                    + ", class=" + originalClassName
                    + ", switching to plain Application via " + reason, error);
        } else {
            Log.w(TAG, "Using plain Application for package=" + packageName
                    + ", class=" + originalClassName
                    + " due to " + reason);
        }
        Application app = AppInstrumentation.get().superNewApplication(cl, Application.class.getName(), context);
        AppInstrumentation.get().installSafeResourcesForPackageContext(packageName, context);
        return app;
    }

    private Application superNewApplication(ClassLoader cl, String className, Context context)
            throws InstantiationException, IllegalAccessException, ClassNotFoundException {
        return super.newApplication(cl, className, context);
    }

    private static boolean shouldUsePlainApplicationDirectly(String packageName, String className) {
        if (Application.class.getName().equals(className) || TextUtils.isEmpty(packageName)) {
            return false;
        }
        return sForcePlainApplicationPackages.contains(packageName);
    }

    private static String resolvePackageName(Context context) {
        if (context == null) {
            return null;
        }
        try {
            return context.getPackageName();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean shouldFallbackToPlainApplication(String className, Context context, Throwable t) {
        if (Application.class.getName().equals(className) || isFrameworkApplicationClass(className)) {
            return false;
        }

        for (Throwable cur = t; cur != null; cur = cur.getCause()) {
            String msg = cur.getMessage();
            if (cur instanceof NullPointerException && isApplicationAttachFailure(cur)) {
                return true;
            }
            if (msg != null && (msg.contains("Unable to instantiate application")
                    || msg.contains("attachBaseContext")
                    || msg.contains("LoadedApk.mPackageName")
                    || msg.contains("LoadedApk.makeApplication"))) {
                return true;
            }
        }
        return false;
    }

    private static boolean isFrameworkApplicationClass(String className) {
        return !TextUtils.isEmpty(className) && className.startsWith("android.");
    }

    private static boolean isApplicationAttachFailure(Throwable t) {
        StackTraceElement[] stackTrace = t != null ? t.getStackTrace() : null;
        if (stackTrace == null) {
            return false;
        }
        for (StackTraceElement element : stackTrace) {
            String cls = element.getClassName();
            String method = element.getMethodName();
            if (("android.app.Application".equals(cls) && "attach".equals(method))
                    || ("android.app.LoadedApk".equals(cls) && method != null && method.contains("makeApplication"))
                    || (method != null && method.contains("attachBaseContext"))) {
                return true;
            }
        }
        return false;
    }

    private static Context ensureNonNullApplicationContext(Context context) {
        if (context == null) {
            return null;
        }
        try {
            if (context.getApplicationContext() != null) {
                return context;
            }
        } catch (Throwable ignored) {
        }

        final Context base = context;
        return new android.content.ContextWrapper(base) {
            @Override
            public Context getApplicationContext() {
                try {
                    Context app = base.getApplicationContext();
                    if (app != null) {
                        return app;
                    }
                } catch (Throwable ignored) {
                }
                return this;
            }
        };
    }

    @Override
    public void callActivityOnCreate(Activity activity, Bundle icicle, PersistableBundle persistentState) {
        checkActivity(activity);
        super.callActivityOnCreate(activity, icicle, persistentState);
        applyActivityOrientation(activity);
        attachLoginWebViewDiagnostics(activity);
    }

    @Override
    public void callActivityOnCreate(Activity activity, Bundle icicle) {
        checkActivity(activity);
        super.callActivityOnCreate(activity, icicle);
        applyActivityOrientation(activity);
        attachLoginWebViewDiagnostics(activity);
    }

    @Override
    public void callActivityOnResume(Activity activity) {
        super.callActivityOnResume(activity);
        applyActivityOrientation(activity);
    }

    private void applyActivityOrientation(Activity activity) {
        try {
            ActivityInfo info = BRActivity.get(activity).mActivityInfo();
            if (info != null && info.screenOrientation != ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED) {
                Log.d(TAG, "applyActivityOrientation: " + activity.getClass().getName()
                        + " screenOrientation=" + info.screenOrientation
                        + " current=" + activity.getRequestedOrientation());
                ActivityManagerCompat.setActivityOrientation(activity, info.screenOrientation);
            }
        } catch (Throwable ignored) {
        }
    }

    private android.webkit.WebView findWebView(android.view.View view) {
        if (view instanceof android.webkit.WebView) {
            return (android.webkit.WebView) view;
        }
        if (view instanceof android.view.ViewGroup) {
            android.view.ViewGroup vg = (android.view.ViewGroup) view;
            for (int i = 0; i < vg.getChildCount(); i++) {
                android.webkit.WebView found = findWebView(vg.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    private void attachLoginWebViewDiagnostics(Activity activity) {
        if (activity == null || !"org.microg.gms.auth.login.LoginActivity".equals(activity.getClass().getName())) {
            return;
        }
        try {
            android.webkit.WebView wv = findWebView(activity.getWindow().getDecorView());
            if (wv == null) {
                Log.e(TAG, "DIAG_WV: WebView not found in LoginActivity");
                return;
            }
            int internetPerm = activity.checkPermission(
                    android.Manifest.permission.INTERNET,
                    android.os.Process.myPid(),
                    android.os.Process.myUid());
            int selfPerm = activity.checkSelfPermission(android.Manifest.permission.INTERNET);
            Log.e(TAG, "DIAG_WV: checkPermission(INTERNET)=" + internetPerm
                    + " checkSelfPermission=" + selfPerm
                    + " cacheMode=" + wv.getSettings().getCacheMode()
                    + " blockNetworkLoads=" + wv.getSettings().getBlockNetworkLoads());
            wv.getSettings().setCacheMode(android.webkit.WebSettings.LOAD_DEFAULT);
            wv.getSettings().setBlockNetworkLoads(false);
            wv.setNetworkAvailable(true);
            wv.setWebChromeClient(new android.webkit.WebChromeClient() {
                @Override
                public boolean onConsoleMessage(android.webkit.ConsoleMessage msg) {
                    Log.e(TAG, "DIAG_WV_JS [" + msg.messageLevel() + "] " + msg.message()
                            + " (" + msg.sourceId() + ":" + msg.lineNumber() + ")");
                    return super.onConsoleMessage(msg);
                }
            });
            android.os.Handler handler = new android.os.Handler(android.os.Looper.getMainLooper());
            Runnable probe = new Runnable() {
                int count = 0;
                @Override
                public void run() {
                    if (activity.isFinishing() || activity.isDestroyed()) return;
                    count++;
                    Log.e(TAG, "DIAG_WV #" + count + " url=" + wv.getUrl() + " vis=" + wv.getVisibility()
                            + " progress=" + wv.getProgress());
                    wv.evaluateJavascript(
                            "(function(){return 'mm='+(typeof window.mm)+' title='+(document.title||'')+' url='+location.href+' text='+(document.body?document.body.innerText.substring(0,250).replace(/\\n/g,' '):'null');})()",
                            value -> Log.e(TAG, "DIAG_WV_DOM #" + count + ": " + value)
                    );
                    if (count < 4) {
                        handler.postDelayed(this, 2500);
                    }
                }
            };
            handler.postDelayed(probe, 2500);
        } catch (Throwable t) {
            Log.e(TAG, "DIAG_WV init error", t);
        }
    }

    @Override
    public void callApplicationOnCreate(Application app) {
        checkHCallback();
        maybeForceStableLocale(app);
        super.callApplicationOnCreate(app);
    }

    private void maybeForceStableLocale(Application app) {
        if (app == null) {
            return;
        }

        String pkg;
        try {
            pkg = app.getPackageName();
        } catch (Throwable ignored) {
            return;
        }

        if (TextUtils.isEmpty(pkg) || !sForcePlainApplicationPackages.contains(pkg)) {
            return;
        }

        installSafeResourcesForPackageContext(pkg, app.getBaseContext());

        try {
            Resources res = app.getResources();
            if (res == null) {
                return;
            }

            Configuration oldConfig = res.getConfiguration();
            Configuration newConfig = new Configuration(oldConfig);
            Locale stableLocale = Locale.US;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                newConfig.setLocale(stableLocale);
            } else {
                newConfig.locale = stableLocale;
            }
            res.updateConfiguration(newConfig, res.getDisplayMetrics());
            Log.w(TAG, "Applied stable-locale resource fallback for package=" + pkg);
        } catch (Throwable t) {
            Log.w(TAG, "Failed to apply stable-locale resource fallback for package=" + pkg, t);
        }
    }

    private void installSafeResourcesForPackageContext(String pkg, Context context) {
        if (TextUtils.isEmpty(pkg) || context == null) {
            return;
        }
        if (!sForcePlainApplicationPackages.contains(pkg)) {
            return;
        }

        try {
            Resources safe = SafeResources.wrap(context.getResources());
            forceResourcesOnContextChain(context, safe);

            Object loadedApk = extractLoadedApk(context);
            if (loadedApk != null) {
                setFieldIfPresent(loadedApk, "mResources", safe);
            }
            Log.w(TAG, "Installed package-root SafeResources for package=" + pkg + " class=" + safe.getClass().getName());
        } catch (Throwable t) {
            Log.w(TAG, "Failed to install package-root SafeResources for package=" + pkg, t);
        }
    }

    private static Object extractLoadedApk(Context context) {
        Class<?> c = context.getClass();
        while (c != null) {
            try {
                Field f = c.getDeclaredField("mPackageInfo");
                f.setAccessible(true);
                return f.get(context);
            } catch (NoSuchFieldException ignored) {
                c = c.getSuperclass();
            } catch (Throwable ignored) {
                return null;
            }
        }
        return null;
    }

    public Activity newActivity(ClassLoader cl, String className, Intent intent) throws InstantiationException, IllegalAccessException, ClassNotFoundException {
        try {
            return super.newActivity(cl, className, intent);
        } catch (ClassNotFoundException e) {
            return mBaseInstrumentation.newActivity(cl, className, intent);
        }
    }
}
