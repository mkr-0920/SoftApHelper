package com.xhy.xp.softaphelper;

import android.content.Context;
import android.content.res.Resources;
import android.net.wifi.SoftApConfiguration;
import android.os.Build;
import android.util.SparseIntArray;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;

final class SoftApChannelHook {
    static final String CLASS_NAME = "com.android.server.wifi.util.ApConfigUtil";
    private static final int BAND_5GHZ = SoftApConfiguration.BAND_5GHZ;
    private static final int[] PREFERRED_CHANNELS = {149, 153, 157, 161, 165};
    // System API constants in AOSP 13–16.
    private static final long ACS_OFFLOAD = 1L;
    private static final int COEX_RESTRICTION_SOFTAP = 1 << 1;

    private SoftApChannelHook() {}

    static void install(Class<?> owner) throws ReflectiveOperationException {
        boolean installed = false;
        for (Method method : owner.getDeclaredMethods()) {
            if (!method.getName().equals("updateApChannelConfig")
                    || !Modifier.isStatic(method.getModifiers()) || method.getReturnType() != int.class) continue;
            Class<?>[] types = method.getParameterTypes();
            if (!HookSignatures.isApChannelUpdate(Arrays.stream(types).map(Class::getName).toArray(String[]::new))) {
                continue;
            }
            WifiApi api = new WifiApi(owner, types[1], types[2], types[6]);
            int success = successResult(Build.VERSION.SDK_INT);
            XposedBridge.hookMethod(method, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    if (param.hasThrowable()) return;
                    try {
                        String outcome = afterUpdate((int) param.getResult(), success, param.args, api);
                        if (outcome != null) MainHook.log("5 GHz ACS " + outcome);
                    } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                        MainHook.logFailure("5 GHz ACS preference", e);
                    }
                }
            });
            MainHook.log("Hook installed: 5 GHz ACS (" + method + ")");
            installed = true;
        }
        if (!installed) MainHook.log("Unsupported updateApChannelConfig signature; system channel selection unchanged");
    }

    static int successResult(int sdk) {
        // Android 13–14 return ApConfigUtil.SUCCESS (0); 15+ return SoftApManager.START_RESULT_SUCCESS (1).
        return sdk < Build.VERSION_CODES.VANILLA_ICE_CREAM ? 0 : 1;
    }

    static String afterUpdate(int result, int success, Object[] args, WifiApi api)
            throws ReflectiveOperationException {
        if (result != success) return null;
        SoftApConfiguration requested = (SoftApConfiguration) args[5];
        ChannelMode requestedMode = modeOf(api.configChannels(requested));
        if (requestedMode == ChannelMode.ABSENT) return null;
        if (requestedMode == ChannelMode.FIXED || api.hasConfigAcs(requested)) {
            return "skipped: existing 5 GHz channel configuration";
        }
        Object capability = args[6];
        if (!api.supportsAcs(capability)) return "skipped: ACS offload unavailable";

        SoftApConfiguration.Builder builder = (SoftApConfiguration.Builder) args[4];
        // A successful update can still replace an automatic 5 GHz request with fixed 2.4 GHz.
        SoftApConfiguration effective = builder.build();
        if (modeOf(api.configChannels(effective)) != ChannelMode.AUTO || api.hasConfigAcs(effective)) {
            return "skipped: system already selected the channel configuration";
        }

        List<Integer> oemAllowed = api.oemAllowedChannels(args[2]);
        int[] supported = api.supportedChannels(capability);
        Set<Integer> unsafeFrequencies = api.hardUnsafeFrequencies(args[1]);
        int[] channels = new int[PREFERRED_CHANNELS.length];
        int count = 0;
        for (int channel : PREFERRED_CHANNELS) {
            if (!oemAllowed.contains(channel) || Arrays.stream(supported).noneMatch(value -> value == channel)) {
                continue;
            }
            if (!unsafeFrequencies.isEmpty() && unsafeFrequencies.contains(api.frequency(channel))) continue;
            channels[count++] = channel;
        }
        if (count == 0) return "skipped: no preferred 5 GHz channels available";
        int[] preferred = Arrays.copyOf(channels, count);
        api.setAllowedChannels(builder, preferred);
        return "preference applied: " + Arrays.toString(preferred);
    }

    private enum ChannelMode { ABSENT, AUTO, FIXED }

    private static ChannelMode modeOf(SparseIntArray channels) {
        ChannelMode mode = ChannelMode.ABSENT;
        for (int i = 0; i < channels.size(); i++) {
            if ((channels.keyAt(i) & BAND_5GHZ) == 0) continue;
            if (channels.valueAt(i) != 0) return ChannelMode.FIXED;
            mode = ChannelMode.AUTO;
        }
        return mode;
    }

    /** Binds hidden members once for the Wi-Fi service class loader that owns the hook. */
    static final class WifiApi {
        private final Method getChannels, getAllowedAcsChannels, setAllowedAcsChannels;
        private final Method areFeaturesSupported, getSupportedChannelList;
        private final Method getWifiInjector, getWifiContext, getOverlayPackage, getCachedString;
        private final Method collectAllowedAcsChannels, getCoexRestrictions, getUnsafeFrequencies, convertFrequency;

        WifiApi(Class<?> owner, Class<?> coex, Class<?> resources, Class<?> capability)
                throws ReflectiveOperationException {
            getChannels = requireMethod(SoftApConfiguration.class, "getChannels");
            getAllowedAcsChannels = requireMethod(SoftApConfiguration.class, "getAllowedAcsChannels", int.class);
            setAllowedAcsChannels = requireMethod(SoftApConfiguration.Builder.class, "setAllowedAcsChannels",
                    int.class, int[].class);
            areFeaturesSupported = requireMethod(capability, "areFeaturesSupported", long.class);
            getSupportedChannelList = requireMethod(capability, "getSupportedChannelList", int.class);

            Class<?> injector = Class.forName("com.android.server.wifi.WifiInjector", false, owner.getClassLoader());
            getWifiInjector = requireMethod(injector, "getInstance");
            getWifiContext = requireMethod(injector, "getContext");
            getOverlayPackage = requireMethod(getWifiContext.getReturnType(), "getWifiOverlayApkPkgName");
            getCachedString = resources == Resources.class ? null : requireMethod(resources, "getString", int.class);
            collectAllowedAcsChannels = requireMethod(owner, "collectAllowedAcsChannels",
                    int.class, String.class, int[].class);
            getCoexRestrictions = requireMethod(coex, "getCoexRestrictions");
            getUnsafeFrequencies = requireMethod(owner, "getUnsafeChannelFreqsFromCoex", coex);
            convertFrequency = requireMethod(owner, "convertChannelToFrequency", int.class, int.class);
        }

        SparseIntArray configChannels(SoftApConfiguration config) throws ReflectiveOperationException {
            return (SparseIntArray) getChannels.invoke(config);
        }

        boolean hasConfigAcs(SoftApConfiguration config) throws ReflectiveOperationException {
            return ((int[]) getAllowedAcsChannels.invoke(config, BAND_5GHZ)).length != 0;
        }

        void setAllowedChannels(SoftApConfiguration.Builder builder, int[] channels)
                throws ReflectiveOperationException {
            setAllowedAcsChannels.invoke(builder, BAND_5GHZ, channels);
        }

        boolean supportsAcs(Object capability) throws ReflectiveOperationException {
            return (boolean) areFeaturesSupported.invoke(capability, ACS_OFFLOAD);
        }

        int[] supportedChannels(Object capability) throws ReflectiveOperationException {
            return (int[]) getSupportedChannelList.invoke(capability, BAND_5GHZ);
        }

        @SuppressWarnings("unchecked")
        List<Integer> oemAllowedChannels(Object resourceArg) throws ReflectiveOperationException {
            Context wifiContext = (Context) getWifiContext.invoke(getWifiInjector.invoke(null));
            String overlayPackage = (String) getOverlayPackage.invoke(wifiContext);
            Resources resources = getCachedString == null ? (Resources) resourceArg : wifiContext.getResources();
            int id = resources.getIdentifier("config_wifiSoftap5gChannelList", "string", overlayPackage);
            if (id == 0) throw new Resources.NotFoundException("config_wifiSoftap5gChannelList");
            String oemConfig = getCachedString == null ? resources.getString(id)
                    : (String) getCachedString.invoke(resourceArg, id);
            // Use the hostapd parser: an empty OEM resource string means no OEM channel restriction.
            return (List<Integer>) collectAllowedAcsChannels.invoke(null, BAND_5GHZ, oemConfig, PREFERRED_CHANNELS);
        }

        @SuppressWarnings("unchecked")
        Set<Integer> hardUnsafeFrequencies(Object coex) throws ReflectiveOperationException {
            if (((int) getCoexRestrictions.invoke(coex) & COEX_RESTRICTION_SOFTAP) == 0) {
                return Collections.emptySet();
            }
            return (Set<Integer>) getUnsafeFrequencies.invoke(null, coex);
        }

        int frequency(int channel) throws ReflectiveOperationException {
            return (int) convertFrequency.invoke(null, channel, BAND_5GHZ);
        }

        private static Method requireMethod(Class<?> owner, String name, Class<?>... parameters)
                throws NoSuchMethodException {
            Method method = ReflectUtils.findMethod(owner, name, parameters);
            if (method == null) throw new NoSuchMethodException(owner.getName() + "." + name);
            return method;
        }
    }
}
