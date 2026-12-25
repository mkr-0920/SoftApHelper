package com.xhy.xp.softaphelper;

import android.net.MacAddress;
import android.net.wifi.SoftApConfiguration;
import android.net.wifi.WifiSsid;
import android.util.SparseIntArray;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.junit.Test;
import static org.junit.Assert.*;

public class HookSignaturesTest {
    private static Class<?>[] softAp(int length) {
        Class<?>[] result = Arrays.copyOf(new Class<?>[]{WifiSsid.class, MacAddress.class,
                String.class, boolean.class, SparseIntArray.class, int.class, int.class,
                boolean.class, long.class, boolean.class, List.class, List.class, int.class,
                boolean.class, boolean.class, boolean.class, boolean.class, long.class,
                List.class, MacAddress.class, Set.class, Set.class, Set.class, int.class}, length);
        if (length >= 25) result[24] = List.class;
        if (length >= 26) result[25] = boolean.class;
        return result;
    }
    @Test public void acceptsVerifiedAndroid13Through16Constructors() {
        assertTrue(HookSignatures.isSoftApConstructor(softAp(24)));
        assertTrue(HookSignatures.isSoftApConstructor(softAp(25)));
        assertTrue(HookSignatures.isSoftApConstructor(softAp(26)));
    }
    @Test public void rejectsCopyConstructorAndShiftedOrExtendedLayouts() {
        assertFalse(HookSignatures.isSoftApConstructor(new Class<?>[]{SoftApConfiguration.class}));
        Class<?>[] shifted = softAp(26);
        shifted[21] = boolean.class;
        assertFalse(HookSignatures.isSoftApConstructor(shifted));
        Class<?>[] extended = Arrays.copyOf(softAp(26), 27);
        extended[26] = int.class;
        assertFalse(HookSignatures.isSoftApConstructor(extended));
        Class<?>[] changedTail = softAp(26);
        changedTail[25] = String.class;
        assertFalse(HookSignatures.isSoftApConstructor(changedTail));
    }
    @Test public void hostapdAcceptsKnownSignaturesOnly() {
        assertTrue(HookSignatures.isHostapdAddAccessPoint(new Class<?>[]{String.class,
                SoftApConfiguration.class, boolean.class, Runnable.class}));
        assertTrue(HookSignatures.isHostapdAddAccessPoint(new Class<?>[]{String.class,
                SoftApConfiguration.class, boolean.class, boolean.class, List.class, Runnable.class}));
        assertFalse(HookSignatures.isHostapdAddAccessPoint(new Class<?>[]{String.class,
                SoftApConfiguration.class, int.class, Runnable.class}));
    }

    @Test public void apChannelUpdateAcceptsTheTwoVerifiedResourceTypes() {
        String[] types = {"com.android.server.wifi.WifiNative", "com.android.server.wifi.coex.CoexManager",
                "android.content.res.Resources", "java.lang.String",
                "android.net.wifi.SoftApConfiguration$Builder", "android.net.wifi.SoftApConfiguration",
                "android.net.wifi.SoftApCapability"};
        assertTrue(HookSignatures.isApChannelUpdate(types));
        types[2] = "android.net.wifi.util.WifiResourceCache";
        assertTrue(HookSignatures.isApChannelUpdate(types));
        types[4] = "android.net.wifi.SoftApConfiguration";
        assertFalse(HookSignatures.isApChannelUpdate(types));
        assertFalse(HookSignatures.isApChannelUpdate(Arrays.copyOf(types, 6)));
    }
    @Test public void recognizesPrefetchedNetworkServiceJarsOnly() {
        assertTrue(HookSignatures.isNetworkServiceJar("/apex/com.android.tethering/javalib/service-connectivity.jar"));
        assertTrue(HookSignatures.isNetworkServiceJar("/apex/com.android.wifi/javalib/service-wifi.jar"));
        assertFalse(HookSignatures.isNetworkServiceJar("/apex/com.android.tethering/javalib/framework-connectivity.jar"));
        assertFalse(HookSignatures.isNetworkServiceJar("/data/app/other.jar"));
        assertFalse(HookSignatures.isNetworkServiceJar(null));
    }
    @Test public void recognizesActualDeviceJarjarHostapdType() {
        assertTrue(HookSignatures.isHostapdNetworkParams("com.android.wifi.x.android.hardware.wifi.hostapd.NetworkParams"));
        assertTrue(HookSignatures.isHostapdNetworkParams("android.hardware.wifi.hostapd.NetworkParams"));
        assertFalse(HookSignatures.isHostapdNetworkParams("vendor.example.NetworkParams"));
    }
    @Test public void reflectionResolvesInheritedPrivateMembersAndExactOverloads() throws Exception {
        Child child = new Child();
        assertEquals(7, ReflectUtils.findField(Child.class, "hidden").getInt(child));
        assertEquals("int", ReflectUtils.findMethod(Child.class, "overloaded", int.class).invoke(child, 1));
        assertEquals("boolean", ReflectUtils.findMethod(Child.class, "overloaded", boolean.class).invoke(child, true));
        assertNull(ReflectUtils.findMethod(Child.class, "overloaded", String.class));
    }
    private static class Parent {
        private int hidden = 7;
        private String overloaded(int value) { return "int"; }
        private String overloaded(boolean value) { return "boolean"; }
    }
    private static class Child extends Parent {}
}
