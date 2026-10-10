package com.xhy.xp.softaphelper;

import android.net.IpPrefix;
import android.net.LinkAddress;
import android.os.IInterface;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.Objects;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

/** Supports the Connectivity coordinator and its jarjar-renamed variant. */
final class RoutingAddressHook {
    private RoutingAddressHook() {}

    static void install(Class<?> klass) {
        for (Method method : klass.getDeclaredMethods()) {
            Class<?>[] types = method.getParameterTypes();
            if (!method.getName().equals("requestStickyDownstreamAddress")
                    || method.getReturnType() != LinkAddress.class || types.length != 3
                    || types[0] != int.class || types[1] != int.class
                    || !types[2].getName().endsWith(".IIpv4PrefixRequest")) continue;
            try {
                requireMapField(klass, "mCachedAddresses");
                requireMapField(klass, "mDownstreams");
                Method conflict = ReflectUtils.findMethod(klass, "getConflictWithUpstream", IpPrefix.class);
                if (conflict == null || conflict.getReturnType() != IpPrefix.class)
                    throw new NoSuchMethodException("getConflictWithUpstream(IpPrefix)");
                addressKeyConstructor(klass);
                XposedBridge.hookMethod(method, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        try {
                            String address = MainHook.addressForType((int) param.args[0]);
                            if (address == null) return;
                            boolean seeded = seedPreferredAddress(param.thisObject,
                                    (int) param.args[0], (int) param.args[1], param.args[2],
                                    MainHook.linkAddress(address));
                            MainHook.log((seeded ? "Preferred address " : "Conflicting prefix; system fallback ") + address);
                            // Do not setResult. The original method registers the request and
                            // retains conflict callbacks and releaseDownstream(). Its caller,
                            // RoutingCoordinatorService, holds the coordinator lock here.
                        } catch (Exception e) {
                            MainHook.logFailure("routing address preference", e);
                        }
                    }
                });
                MainHook.log("Hook installed: " + method);
            } catch (Exception e) {
                MainHook.logFailure("unsupported coordinator " + klass.getName(), e);
            }
            return;
        }
        MainHook.log("Unsupported coordinator signature: " + klass.getName());
    }

    @SuppressWarnings("unchecked")
    static boolean seedPreferredAddress(Object coordinator, int type, int scope,
            Object request, LinkAddress preferred) throws Exception {
        Class<?> klass = coordinator.getClass();
        Map<Object, LinkAddress> cache = (Map<Object, LinkAddress>)
                requireMapField(klass, "mCachedAddresses").get(coordinator);
        Map<Object, LinkAddress> downstreams = (Map<Object, LinkAddress>)
                requireMapField(klass, "mDownstreams").get(coordinator);
        Object key = addressKeyConstructor(klass).newInstance(type, scope);
        Method upstream = ReflectUtils.findMethod(klass, "getConflictWithUpstream", IpPrefix.class);
        if (upstream == null) throw new NoSuchMethodException("getConflictWithUpstream");
        boolean conflict = upstream.invoke(coordinator, MainHook.ipPrefix(preferred)) != null;
        for (Map.Entry<Object, LinkAddress> entry : cache.entrySet()) {
            if (!key.equals(entry.getKey()) && overlaps(preferred, entry.getValue())) conflict = true;
        }
        for (Map.Entry<Object, LinkAddress> entry : downstreams.entrySet()) {
            Method getRequest = ReflectUtils.findMethod(entry.getKey().getClass(), "getRequest");
            if (getRequest == null) throw new NoSuchMethodException("Ipv4PrefixRequest.getRequest");
            if (!sameRequest(request, getRequest.invoke(entry.getKey()))
                    && overlaps(preferred, entry.getValue())) conflict = true;
        }
        if (conflict) {
            // Prevent the original sticky path from reusing this conflicting fixed prefix.
            LinkAddress cached = cache.get(key);
            if (cached != null && overlaps(preferred, cached)) cache.remove(key);
            return false;
        }
        cache.put(key, preferred);
        return true;
    }

    static boolean overlaps(LinkAddress first, LinkAddress second) {
        byte[] a = first.getAddress().getAddress();
        byte[] b = second.getAddress().getAddress();
        if (a.length != b.length) return false;
        int bits = Math.min(first.getPrefixLength(), second.getPrefixLength());
        for (int i = 0; bits > 0; i++, bits -= 8) {
            int mask = (0xff << (8 - Math.min(8, bits))) & 0xff;
            if ((a[i] & mask) != (b[i] & mask)) return false;
        }
        return true;
    }

    private static boolean sameRequest(Object first, Object second) {
        if (first instanceof IInterface && second instanceof IInterface)
            return Objects.equals(((IInterface) first).asBinder(), ((IInterface) second).asBinder());
        return Objects.equals(first, second);
    }

    private static Field requireMapField(Class<?> klass, String name) throws NoSuchFieldException {
        Field field = ReflectUtils.findField(klass, name);
        if (field == null || !Map.class.isAssignableFrom(field.getType()))
            throw new NoSuchFieldException(klass.getName() + "." + name + " (Map)");
        return field;
    }

    private static Constructor<?> addressKeyConstructor(Class<?> klass) throws NoSuchMethodException {
        for (Class<?> current = klass; current != null; current = current.getSuperclass()) {
            for (Class<?> nested : current.getDeclaredClasses()) {
                if (nested.getSimpleName().equals("AddressKey")) {
                    Constructor<?> constructor = nested.getDeclaredConstructor(int.class, int.class);
                    constructor.setAccessible(true);
                    return constructor;
                }
            }
        }
        throw new NoSuchMethodException("AddressKey(int, int)");
    }
}
