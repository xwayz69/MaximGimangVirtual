package top.niunaijun.blackbox.fake.service;

import android.content.pm.PackageManager;

import black.android.app.BRActivityThread;
import black.android.app.BRContextImpl;
import black.android.os.BRServiceManager;
import black.android.permission.BRIPermissionManagerStub;
import top.niunaijun.blackbox.BlackBoxCore;
import top.niunaijun.blackbox.fake.hook.BinderInvocationStub;
import top.niunaijun.blackbox.fake.service.base.PkgMethodProxy;
import top.niunaijun.blackbox.fake.service.base.ValueMethodProxy;
import top.niunaijun.blackbox.utils.Reflector;
import top.niunaijun.blackbox.utils.compat.BuildCompat;


public class IPermissionManagerProxy extends BinderInvocationStub {
    public static final String TAG = "IPermissionManagerProxy";

    private static final String P = "permissionmgr";

    public IPermissionManagerProxy() {
        super(BRServiceManager.get().getService(P));
    }

    @Override
    protected Object getWho() {
        return BRIPermissionManagerStub.get().asInterface(BRServiceManager.get().getService(P));
    }

    @Override
    protected void inject(Object baseInvocation, Object proxyInvocation) {
        replaceSystemService("permissionmgr");
        BRActivityThread.getWithException()._set_sPermissionManager(proxyInvocation);
        
    }

    @Override
    protected void onBindMethod() {
        super.onBindMethod();
        addMethodHook(new ValueMethodProxy("addPermissionAsync", true));
        addMethodHook(new ValueMethodProxy("addPermission", true));
        addMethodHook(new ValueMethodProxy("performDexOpt", true));
        addMethodHook(new ValueMethodProxy("performDexOptIfNeeded", false));
        addMethodHook(new ValueMethodProxy("performDexOptSecondary", true));
        addMethodHook(new ValueMethodProxy("addOnPermissionsChangeListener", 0));
        addMethodHook(new ValueMethodProxy("removeOnPermissionsChangeListener", 0));
        addMethodHook(new ValueMethodProxy("checkDeviceIdentifierAccess", false));
        addMethodHook(new PkgMethodProxy("shouldShowRequestPermissionRationale"));
        addMethodHook(new top.niunaijun.blackbox.fake.hook.MethodHook() {
            @Override
            protected String getMethodName() {
                return "checkPermission";
            }

            @Override
            protected Object hook(Object who, java.lang.reflect.Method method, Object[] args) throws Throwable {
                if (args != null && args.length > 0 && args[0] instanceof String) {
                    String perm = (String) args[0];
                    if (android.Manifest.permission.INTERNET.equals(perm)
                            || android.Manifest.permission.ACCESS_NETWORK_STATE.equals(perm)) {
                        return PackageManager.PERMISSION_GRANTED;
                    }
                }
                if (args != null) {
                    for (int i = 0; i < args.length; i++) {
                        if (args[i] instanceof String && BlackBoxCore.getBPackageManager().isInstalled((String) args[i], top.niunaijun.blackbox.app.BActivityThread.getUserId())) {
                            args[i] = BlackBoxCore.getHostPkg();
                        }
                    }
                }
                return method.invoke(who, args);
            }
        });
        addMethodHook(new top.niunaijun.blackbox.fake.hook.MethodHook() {
            @Override
            protected String getMethodName() {
                return "checkUidPermission";
            }

            @Override
            protected Object hook(Object who, java.lang.reflect.Method method, Object[] args) throws Throwable {
                if (args != null && args.length > 0 && args[0] instanceof String) {
                    String perm = (String) args[0];
                    if (android.Manifest.permission.INTERNET.equals(perm)
                            || android.Manifest.permission.ACCESS_NETWORK_STATE.equals(perm)) {
                        return PackageManager.PERMISSION_GRANTED;
                    }
                }
                return method.invoke(who, args);
            }
        });
        if (BuildCompat.isOreo()) {
            addMethodHook(new ValueMethodProxy("notifyDexLoad", 0));
            addMethodHook(new ValueMethodProxy("notifyPackageUse", 0));
            addMethodHook(new ValueMethodProxy("setInstantAppCookie", false));
            addMethodHook(new ValueMethodProxy("isInstantApp", false));
        }
    }

    @Override
    public Object invoke(Object proxy, java.lang.reflect.Method method, Object[] args) throws Throwable {
        String name = method.getName();
        if (name.contains("Permission") || name.contains("permission") || name.contains("check")) {
            android.util.Log.e(TAG, "DIAG_PERM: " + name + " args=" + java.util.Arrays.toString(args));
            if (args != null && args.length > 0 && args[0] instanceof String) {
                String perm = (String) args[0];
                if (android.Manifest.permission.INTERNET.equals(perm)
                        || android.Manifest.permission.ACCESS_NETWORK_STATE.equals(perm)) {
                    return PackageManager.PERMISSION_GRANTED;
                }
            }
        }
        return super.invoke(proxy, method, args);
    }

    @Override
    public boolean isBadEnv() {
        return false;
    }

}
