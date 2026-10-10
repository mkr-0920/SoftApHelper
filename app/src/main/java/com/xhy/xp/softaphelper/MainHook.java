package com.xhy.xp.softaphelper;

import android.annotation.TargetApi;
import android.net.IpPrefix;
import android.net.LinkAddress;
import android.net.MacAddress;
import android.net.wifi.SoftApConfiguration;
import android.os.Build;
import android.util.SparseIntArray;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.net.InetAddress;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XC_MethodReplacement;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class MainHook implements IXposedHookLoadPackage {
    public static final String TAG = "SoftApHelper";
    private static final String WIFI_HOST_IFACE_ADDR = BuildConfig.WIFI_HOST_IFACE_ADDR;
    private static final int BAND_5GHZ = 2;
    private static final int CHANNEL_WIDTH_320MHZ = 11;
    private static final boolean shouldStaticBSSID = BuildConfig.STATIC_BSSID;
    private static final Set<Class<?>> installedClasses = new HashSet<>();
    private static boolean watchingClasses;
    private static boolean watchingSystemLoaders;
    private static final String[] MODULE_CLASSES = {
            "com.android.server.connectivity.tethering.TetherInterfaceStateMachine",
            "android.net.ip.IpServer", "android.net.dhcp.DhcpServingParamsParcelExt",
            "android.net.connectivity.com.android.net.module.util.PrivateAddressCoordinator",
            "com.android.net.module.util.PrivateAddressCoordinator",
            "com.android.server.wifi.HostapdHalAidlImp",
            "com.android.server.wifi.HostapdHalHidlImp", "com.android.server.wifi.HostapdHal"
    };

    static String addressForType(int type) {
        switch (type) {
            case 0: return WIFI_HOST_IFACE_ADDR + "/24";
            case 1: // USB
            case 4: return "192.168.42.1/24"; // NCM: conflicts fall back to system allocation.
            case 2: return "192.168.44.1/24";
            case 3: return "192.168.49.1/24";
            case 5: return "192.168.45.1/24";
            default: return null;
        }
    }

    static LinkAddress linkAddress(String address) throws Exception {
        Constructor<LinkAddress> constructor = LinkAddress.class.getDeclaredConstructor(String.class);
        constructor.setAccessible(true);
        return constructor.newInstance(address);
    }

    static IpPrefix ipPrefix(LinkAddress address) throws Exception {
        // This constructor existed as a hidden API before becoming public in Android 13.
        Constructor<IpPrefix> constructor = IpPrefix.class.getDeclaredConstructor(InetAddress.class, int.class);
        constructor.setAccessible(true);
        return constructor.newInstance(address.getAddress(), address.getPrefixLength());
    }

    static void log(String message) {
        XposedBridge.log("[" + TAG + "] " + message);
    }

    static void logFailure(String operation, Throwable error) {
        log(operation + " failed (SDK " + Build.VERSION.SDK_INT + "): " + error);
        XposedBridge.log(error);
    }

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam param) {
        log("Loading in " + param.packageName + "/" + param.processName + ", SDK " + Build.VERSION.SDK_INT);
        // Connectivity and Wi-Fi use child class loaders. Wait for late-loaded classes too.
        try {
            watchClassLoading();
        } catch (Exception | LinkageError e) {
            logFailure("late class-loading hooks", e);
        }
        if (param.packageName.equals("android")) discoverSystemServerLoaders(param.classLoader);
        probeLoader(param.classLoader);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) installClass(SoftApConfiguration.class);
    }

    private static void probeLoader(ClassLoader loader) {
        if (loader == null) return;
        for (String name : MODULE_CLASSES) {
            try {
                installClass(loader.loadClass(name));
            } catch (ClassNotFoundException ignored) {
                // Expected for a different module's classes, or modules loaded later.
            } catch (Exception | LinkageError e) {
                logFailure("load " + name, e);
            }
        }
    }

    private static void discoverSystemServerLoaders(ClassLoader parent) {
        try {
            Class<?> factory = Class.forName("com.android.internal.os.SystemServerClassLoaderFactory", false, parent);
            if (!watchingSystemLoaders) {
                Method getLoader = ReflectUtils.findMethod(factory, "getOrCreateClassLoader",
                        String.class, ClassLoader.class, boolean.class);
                if (getLoader != null && ClassLoader.class.isAssignableFrom(getLoader.getReturnType())) {
                    XposedBridge.hookMethod(getLoader, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            if (!param.hasThrowable() && param.getResult() instanceof ClassLoader
                                    && HookSignatures.isNetworkServiceJar((String) param.args[0])) {
                                log("System service loader: " + param.args[0]);
                                probeLoader((ClassLoader) param.getResult());
                            }
                        }
                    });
                    watchingSystemLoaders = true;
                }
            }
            // Android prefetches these APEX loaders in zygote, before module callbacks.
            // Watching loadClass alone cannot discover already loaded/preloaded classes.
            Field cached = ReflectUtils.findField(factory, "sLoadedPaths");
            if (cached == null || !(cached.get(null) instanceof Map<?, ?>)) {
                log("System service loader cache unavailable");
                return;
            }
            Map<?, ?> loaders = (Map<?, ?>) cached.get(null);
            for (Object path : new ArrayList<>(loaders.keySet())) {
                Object loader = loaders.get(path);
                if (path instanceof String && HookSignatures.isNetworkServiceJar((String) path)
                        && loader instanceof ClassLoader) {
                    log("Prefetched system service loader: " + path);
                    probeLoader((ClassLoader) loader);
                }
            }
        } catch (ClassNotFoundException ignored) {
            // The factory is absent on older Android; keep the ordinary loader path.
        } catch (Exception | LinkageError e) {
            logFailure("system service loader discovery", e);
        }
    }

    private static synchronized void watchClassLoading() {
        if (watchingClasses) return;
        XC_MethodHook callback = new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                if (param.hasThrowable() || !isWatchedName((String) param.args[0])) return;
                if (param.getResult() instanceof Class<?>) installClass((Class<?>) param.getResult());
            }
        };
        for (Method method : ClassLoader.class.getDeclaredMethods()) {
            if (method.getName().equals("loadClass") && method.getReturnType() == Class.class
                    && (Arrays.equals(method.getParameterTypes(), new Class<?>[]{String.class})
                    || Arrays.equals(method.getParameterTypes(), new Class<?>[]{String.class, boolean.class}))) {
                XposedBridge.hookMethod(method, callback);
            }
        }
        watchingClasses = true;
    }

    private static boolean isWatchedName(String name) {
        return name.equals("android.net.ip.IpServer")
                || name.equals("android.net.dhcp.DhcpServingParamsParcelExt")
                || name.equals("com.android.server.connectivity.tethering.TetherInterfaceStateMachine")
                || name.equals("android.net.connectivity.com.android.net.module.util.PrivateAddressCoordinator")
                || name.equals("com.android.net.module.util.PrivateAddressCoordinator")
                || name.equals("com.android.server.wifi.HostapdHalAidlImp")
                || name.equals("com.android.server.wifi.HostapdHalHidlImp")
                || name.equals("com.android.server.wifi.HostapdHal");
    }

    private static void installClass(Class<?> klass) {
        synchronized (installedClasses) {
            if (!installedClasses.add(klass)) return;
        }
        try {
            String name = klass.getName();
            if (name.endsWith(".PrivateAddressCoordinator")) {
                RoutingAddressHook.install(klass);
            } else if (name.equals("android.net.ip.IpServer") || name.endsWith(".TetherInterfaceStateMachine")) {
                installIpHook(klass);
            } else if (name.equals("android.net.dhcp.DhcpServingParamsParcelExt")) {
                Method method = ReflectUtils.findMethod(klass, "setMetered", boolean.class);
                if (method == null || method.getReturnType() != klass) {
                    log("Unsupported DHCP setMetered signature: " + klass.getName());
                    return;
                }
                hookFalseArgument(method, 0);
            } else if (name.equals("android.net.wifi.SoftApConfiguration")) {
                installSoftApHook(klass);
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                    && name.startsWith("com.android.server.wifi.HostapdHal")) {
                installHostapdHook(klass);
            }
        } catch (Exception | LinkageError e) {
            logFailure("install " + klass.getName(), e);
        }
    }

    private static void installIpHook(Class<?> klass) throws Exception {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return;
        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.Q) {
            Method method = ReflectUtils.findMethod(klass, "getRandomWifiIPv4Address");
            if (method == null || method.getReturnType() != String.class) {
                log("Unsupported legacy IP signature: " + klass.getName());
                return;
            }
            XposedBridge.hookMethod(method, XC_MethodReplacement.returnConstant(WIFI_HOST_IFACE_ADDR));
            log("Hook installed: " + method);
            return;
        }
        if (ReflectUtils.findField(klass, "mRoutingCoordinator") != null) {
            log("IP allocation uses RoutingCoordinator; retaining original IpServer flow");
            return;
        }
        Field type = ReflectUtils.findField(klass, "mInterfaceType");
        Field coordinator = ReflectUtils.findField(klass, "mPrivateAddressCoordinator");
        if (type == null || type.getType() != int.class || coordinator == null) {
            log("Unsupported IpServer fields; retaining system allocation");
            return;
        }
        Method method = ReflectUtils.findMethod(klass, "requestIpv4Address", int.class, boolean.class);
        if (method == null) method = ReflectUtils.findMethod(klass, "requestIpv4Address", boolean.class);
        if (method == null) method = ReflectUtils.findMethod(klass, "requestIpv4Address");
        if (method == null || method.getReturnType() != LinkAddress.class) {
            log("Unsupported requestIpv4Address signature: " + klass.getName());
            return;
        }
        XposedBridge.hookMethod(method, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                try {
                    if (!StackUtils.isCallingFrom(klass.getName(), "configureIPv4")) return;
                    String address = addressForType(type.getInt(param.thisObject));
                    if (address == null) return;
                    Field explicit = ReflectUtils.findField(klass, "mStaticIpv4ServerAddr");
                    if (explicit != null && explicit.get(param.thisObject) != null) return;
                    LinkAddress preferred = linkAddress(address);
                    Object allocator = coordinator.get(param.thisObject);
                    if (allocator == null || hasLegacyConflict(allocator, ipPrefix(preferred))) {
                        log("Prefix conflict or unsupported checker; system fallback " + address);
                        return;
                    }
                    param.setResult(preferred);
                    log("Fixed legacy address: " + address);
                } catch (Exception e) {
                    logFailure("legacy fixed IP", e);
                }
            }
        });
        log("Hook installed: " + method);
    }

    private static boolean hasLegacyConflict(Object allocator, IpPrefix prefix) throws Exception {
        Method conflict = ReflectUtils.findMethod(allocator.getClass(), "getConflictPrefix", IpPrefix.class);
        if (conflict != null) return conflict.invoke(allocator, prefix) != null;
        Method downstream = ReflectUtils.findMethod(allocator.getClass(), "isDownstreamPrefixInUse", IpPrefix.class);
        Method upstream = ReflectUtils.findMethod(allocator.getClass(), "isConflictWithUpstream", IpPrefix.class);
        if (downstream == null || upstream == null) return true;
        return (boolean) downstream.invoke(allocator, prefix) || (boolean) upstream.invoke(allocator, prefix);
    }

    @TargetApi(Build.VERSION_CODES.TIRAMISU)
    private static void installSoftApHook(Class<?> klass) {
        int count = 0;
        for (Constructor<?> constructor : klass.getDeclaredConstructors()) {
            if (!HookSignatures.isSoftApConstructor(constructor.getParameterTypes())) continue;
            XposedBridge.hookMethod(constructor, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (!(param.args[4] instanceof SparseIntArray) || !(param.args[21] instanceof Set<?>)) return;
                    SparseIntArray channels = (SparseIntArray) param.args[4];
                    Set<?> allowed = (Set<?>) param.args[21];
                    if (shouldStaticBSSID) param.args[1] = MacAddress.fromString("aa:bb:cc:dd:ee:ff");
                    if (channels.indexOfKey(BAND_5GHZ) >= 0 && channels.get(BAND_5GHZ) == 0 && allowed.isEmpty()) {
                        param.args[21] = new HashSet<>(Arrays.asList(149, 153, 157, 161, 165));
                        param.args[23] = CHANNEL_WIDTH_320MHZ;
                        log("5 GHz ACS preference set; actual channel/bandwidth depends on hardware and upstream");
                    }
                }
            });
            count++;
            log("Hook installed: " + constructor);
        }
        if (count == 0) log("Unsupported SoftApConfiguration constructor; settings unchanged");
    }

    private static void installHostapdHook(Class<?> klass) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return;
        Method prepare = ReflectUtils.findMethod(klass, "prepareNetworkParams", boolean.class, SoftApConfiguration.class);
        if (prepare != null && HookSignatures.isHostapdNetworkParams(prepare.getReturnType().getName())) {
            hookFalseArgument(prepare, 0);
            return;
        }
        int count = 0;
        for (Method method : klass.getDeclaredMethods()) {
            if (method.getName().equals("addAccessPoint") && method.getReturnType() == boolean.class
                    && HookSignatures.isHostapdAddAccessPoint(method.getParameterTypes())) {
                hookFalseArgument(method, 2);
                count++;
            }
        }
        if (count == 0) log("Unsupported hostapd signature: " + klass.getName());
    }

    private static void hookFalseArgument(Method method, int index) {
        XposedBridge.hookMethod(method, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                param.args[index] = false;
            }
        });
        log("Hook installed: " + method);
    }
}
