package com.xhy.xp.softaphelper;

import android.net.IpPrefix;
import android.net.LinkAddress;
import android.os.IBinder;
import android.os.IInterface;
import java.net.InetAddress;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import org.junit.Test;
import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

public class RoutingAddressHookTest {
    @Test public void preferredAddressIsRegisteredAndReleasedByOriginalFlow() throws Exception {
        Coordinator coordinator = new Coordinator();
        Object request = new Object();
        LinkAddress preferred = address("192.168.43.1", 24);
        assertTrue(RoutingAddressHook.seedPreferredAddress(coordinator, 0, 1, request, preferred));
        assertTrue(coordinator.mDownstreams.isEmpty());
        assertSame(preferred, coordinator.allocate(0, 1, request));
        assertEquals(1, coordinator.mDownstreams.size());
        coordinator.release(request);
        assertTrue(coordinator.mDownstreams.isEmpty());
        assertTrue(RoutingAddressHook.seedPreferredAddress(coordinator, 0, 1, request, preferred));
    }

    @Test public void upstreamConflictRemovesStalePreferredCache() throws Exception {
        Coordinator coordinator = new Coordinator();
        LinkAddress preferred = address("192.168.43.1", 24);
        coordinator.mCachedAddresses.put(new Coordinator.AddressKey(0, 1), preferred);
        coordinator.upstreamConflict = mock(IpPrefix.class);
        assertFalse(RoutingAddressHook.seedPreferredAddress(coordinator, 0, 1, new Object(), preferred));
        assertTrue(coordinator.mCachedAddresses.isEmpty());
    }

    @Test public void upstreamConflictPreservesUnrelatedCachedAddress() throws Exception {
        Coordinator coordinator = new Coordinator();
        LinkAddress random = address("172.20.1.1", 24);
        coordinator.mCachedAddresses.put(new Coordinator.AddressKey(0, 1), random);
        coordinator.upstreamConflict = mock(IpPrefix.class);
        assertFalse(RoutingAddressHook.seedPreferredAddress(coordinator, 0, 1, new Object(), address("192.168.43.1", 24)));
        assertSame(random, coordinator.mCachedAddresses.get(new Coordinator.AddressKey(0, 1)));
    }

    @Test public void usbAndNcmCannotReserveSamePrefix() throws Exception {
        Coordinator coordinator = new Coordinator();
        LinkAddress usb = address("192.168.42.1", 24);
        coordinator.mCachedAddresses.put(new Coordinator.AddressKey(1, 1), usb);
        assertFalse(RoutingAddressHook.seedPreferredAddress(coordinator, 4, 1, new Object(), usb));
        assertFalse(coordinator.mCachedAddresses.containsKey(new Coordinator.AddressKey(4, 1)));
    }

    @Test public void otherScopeCannotReserveSamePrefix() throws Exception {
        Coordinator coordinator = new Coordinator();
        LinkAddress wifi = address("192.168.43.1", 24);
        coordinator.mCachedAddresses.put(new Coordinator.AddressKey(0, 0), wifi);
        assertFalse(RoutingAddressHook.seedPreferredAddress(coordinator, 0, 1, new Object(), wifi));
    }

    @Test public void activeUncachedDownstreamBlocksPreferredPrefix() throws Exception {
        Coordinator coordinator = new Coordinator();
        coordinator.mDownstreams.put(new RequestKey(new Object()), address("192.168.43.200", 24));
        assertFalse(RoutingAddressHook.seedPreferredAddress(coordinator, 0, 1, new Object(), address("192.168.43.1", 24)));
        assertTrue(coordinator.mCachedAddresses.isEmpty());
    }

    @Test public void repeatedRequestRecognizesSameBinderThroughDifferentProxy() throws Exception {
        Coordinator coordinator = new Coordinator();
        IBinder binder = mock(IBinder.class);
        IInterface first = mock(IInterface.class);
        IInterface second = mock(IInterface.class);
        when(first.asBinder()).thenReturn(binder);
        when(second.asBinder()).thenReturn(binder);
        LinkAddress preferred = address("192.168.43.1", 24);
        coordinator.mDownstreams.put(new RequestKey(first), preferred);
        assertTrue(RoutingAddressHook.seedPreferredAddress(coordinator, 0, 1, second, preferred));
    }

    @Test public void unknownDownstreamLayoutDoesNotMutateCache() throws Exception {
        Coordinator coordinator = new Coordinator();
        coordinator.mDownstreams.put(new Object(), address("172.20.1.1", 24));
        assertThrows(NoSuchMethodException.class, () -> RoutingAddressHook.seedPreferredAddress(
                coordinator, 0, 1, new Object(), address("192.168.43.1", 24)));
        assertTrue(coordinator.mCachedAddresses.isEmpty());
    }

    @Test public void prefixOverlapUsesShortestMaskIncludingNonByteBoundary() throws Exception {
        assertTrue(RoutingAddressHook.overlaps(address("192.168.42.1", 23), address("192.168.43.1", 24)));
        assertFalse(RoutingAddressHook.overlaps(address("192.168.42.1", 24), address("192.168.43.1", 24)));
        assertTrue(RoutingAddressHook.overlaps(address("192.168.43.1", 25), address("192.168.43.126", 25)));
        assertFalse(RoutingAddressHook.overlaps(address("192.168.43.1", 25), address("192.168.43.128", 25)));
    }

    @Test public void unsupportedInterfaceHasNoAddress() {
        assertNull(MainHook.addressForType(-1));
        assertNull(MainHook.addressForType(6));
        assertNull(MainHook.addressForType(100));
        assertEquals(MainHook.addressForType(1), MainHook.addressForType(4));
    }

    private static LinkAddress address(String ip, int prefix) throws Exception {
        LinkAddress result = mock(LinkAddress.class);
        when(result.getAddress()).thenReturn(InetAddress.getByName(ip));
        when(result.getPrefixLength()).thenReturn(prefix);
        return result;
    }

    // Model the verified AOSP coordinator shape; Android address objects are mocked so these
    // tests run on the JVM without pretending to exercise Xposed injection or a device's ROM.
    private static class Coordinator {
        final Map<Object, LinkAddress> mCachedAddresses = new HashMap<>();
        final Map<Object, LinkAddress> mDownstreams = new HashMap<>();
        IpPrefix upstreamConflict;
        private IpPrefix getConflictWithUpstream(IpPrefix ignored) { return upstreamConflict; }
        LinkAddress allocate(int type, int scope, Object request) {
            LinkAddress cached = mCachedAddresses.get(new AddressKey(type, scope));
            mDownstreams.put(new RequestKey(request), cached);
            return cached;
        }
        void release(Object request) { mDownstreams.remove(new RequestKey(request)); }
        private static class AddressKey {
            final int type, scope;
            private AddressKey(int type, int scope) { this.type = type; this.scope = scope; }
            @Override public boolean equals(Object other) {
                return other instanceof AddressKey && ((AddressKey) other).type == type
                        && ((AddressKey) other).scope == scope;
            }
            @Override public int hashCode() { return Objects.hash(type, scope); }
        }
    }
    private static class RequestKey {
        final Object request;
        RequestKey(Object request) { this.request = request; }
        public Object getRequest() { return request; }
        @Override public boolean equals(Object other) {
            return other instanceof RequestKey && Objects.equals(request, ((RequestKey) other).request);
        }
        @Override public int hashCode() { return request.hashCode(); }
    }
}
