package com.xhy.xp.softaphelper;

/** Accept layouts verified against AOSP rather than guessing indices. */
final class HookSignatures {
    private HookSignatures() {}

    static boolean isNetworkServiceJar(String path) {
        return path != null && (path.endsWith("/service-connectivity.jar")
                || path.endsWith("/service-wifi.jar"));
    }

    static boolean isHostapdNetworkParams(String name) {
        return name.equals("android.hardware.wifi.hostapd.NetworkParams")
                || name.equals("com.android.wifi.x.android.hardware.wifi.hostapd.NetworkParams");
    }

    static boolean isSoftApConstructor(Class<?>[] types) {
        if (types.length < 24 || types.length > 26) return false;
        String[] prefix = {
                "android.net.wifi.WifiSsid", "android.net.MacAddress", "java.lang.String",
                "boolean", "android.util.SparseIntArray", "int", "int", "boolean", "long",
                "boolean", "java.util.List", "java.util.List", "int", "boolean", "boolean",
                "boolean", "boolean", "long", "java.util.List", "android.net.MacAddress",
                "java.util.Set", "java.util.Set", "java.util.Set", "int"
        };
        for (int i = 0; i < prefix.length; i++)
            if (!types[i].getName().equals(prefix[i])) return false;
        if (types.length >= 25 && types[24] != java.util.List.class) return false;
        return types.length != 26 || types[25] == boolean.class;
    }

    static boolean isHostapdAddAccessPoint(Class<?>[] types) {
        // Android 13-15: String, config, metered, Runnable.
        // Android 16: additionally MLO and instance identities before Runnable.
        if (types.length != 4 && types.length != 6) return false;
        if (types[0] != String.class || !types[1].getName().equals("android.net.wifi.SoftApConfiguration")
                || types[2] != boolean.class || types[types.length - 1] != Runnable.class) return false;
        return types.length == 4 || (types[3] == boolean.class && types[4] == java.util.List.class);
    }
}
