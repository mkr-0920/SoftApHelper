package com.xhy.xp.softaphelper;

import android.net.wifi.SoftApConfiguration;
import android.util.SparseIntArray;
import java.util.Arrays;
import java.util.Collections;
import org.junit.Before;
import org.junit.Test;
import static org.junit.Assert.*;
import static org.mockito.AdditionalMatchers.aryEq;
import static org.mockito.Mockito.*;

public class SoftApChannelHookTest {
    private static final int BAND_2GHZ = SoftApConfiguration.BAND_2GHZ;
    private static final int BAND_5GHZ = SoftApConfiguration.BAND_5GHZ;

    private final SoftApChannelHook.WifiApi api = mock(SoftApChannelHook.WifiApi.class);
    private final SoftApConfiguration config = mock(SoftApConfiguration.class);
    private final SoftApConfiguration effective = mock(SoftApConfiguration.class);
    private final SoftApConfiguration.Builder builder = mock(SoftApConfiguration.Builder.class);
    private final Object coex = new Object();
    private final Object resources = new Object();
    private final Object capability = new Object();
    private final Object[] args = {new Object(), coex, resources, "CN", builder, config, capability};

    @Before public void automatic5Ghz() throws Exception {
        SparseIntArray automatic = channels(BAND_5GHZ, 0);
        when(api.configChannels(config)).thenReturn(automatic);
        when(builder.build()).thenReturn(effective);
        when(api.configChannels(effective)).thenReturn(automatic);
        when(api.supportsAcs(capability)).thenReturn(true);
        when(api.oemAllowedChannels(resources)).thenReturn(Arrays.asList(149, 153, 157, 161));
        when(api.supportedChannels(capability)).thenReturn(new int[]{153, 157, 161, 165});
        when(api.hardUnsafeFrequencies(coex)).thenReturn(Collections.emptySet());
    }

    @Test public void appliesOemCapabilityAndHardCoexistenceIntersectionToLaunchBuilder() throws Exception {
        when(api.hardUnsafeFrequencies(coex)).thenReturn(Collections.singleton(5785));
        when(api.frequency(153)).thenReturn(5765);
        when(api.frequency(157)).thenReturn(5785);
        when(api.frequency(161)).thenReturn(5805);
        assertEquals("preference applied: [153, 161]", afterSuccess());
        verify(api).setAllowedChannels(same(builder), aryEq(new int[]{153, 161}));
    }

    @Test public void supportsMixedBandMasksAndSeparateBandEntries() throws Exception {
        SparseIntArray mixed = channels(BAND_2GHZ | BAND_5GHZ, 0);
        SparseIntArray separate = channels(BAND_2GHZ, 6, BAND_5GHZ, 0);
        when(api.configChannels(config)).thenReturn(mixed, separate);
        when(api.configChannels(effective)).thenReturn(mixed, separate);
        afterSuccess();
        afterSuccess();
        verify(api, times(2)).setAllowedChannels(same(builder), aryEq(new int[]{153, 157, 161}));
    }

    @Test public void preservesAnExplicit5GhzChannel() throws Exception {
        SparseIntArray fixed = channels(BAND_2GHZ, 0, BAND_5GHZ, 36);
        when(api.configChannels(config)).thenReturn(fixed);
        assertEquals("skipped: existing 5 GHz channel configuration", afterSuccess());
        verify(api, never()).setAllowedChannels(any(), any());
    }

    @Test public void preservesCallerAndSystemAcsLists() throws Exception {
        when(api.hasConfigAcs(config)).thenReturn(true, false);
        when(api.hasConfigAcs(effective)).thenReturn(true);
        assertEquals("skipped: existing 5 GHz channel configuration", afterSuccess());
        assertEquals("skipped: system already selected the channel configuration", afterSuccess());
        verify(api, never()).setAllowedChannels(any(), any());
    }

    @Test public void doesNotApplyWhenAcsOffloadIsUnavailable() throws Exception {
        when(api.supportsAcs(capability)).thenReturn(false);
        assertEquals("skipped: ACS offload unavailable", afterSuccess());
        verify(api, never()).setAllowedChannels(any(), any());
    }

    @Test public void retainsSystemFallbackToFixed24GhzAfterSuccess() throws Exception {
        SparseIntArray fallback = channels(BAND_2GHZ, 6);
        when(api.configChannels(effective)).thenReturn(fallback);
        assertEquals("skipped: system already selected the channel configuration", afterSuccess());
        verify(api, never()).setAllowedChannels(any(), any());
    }

    @Test public void emptyIntersectionLeavesSystemSelectionInCharge() throws Exception {
        when(api.supportedChannels(capability)).thenReturn(new int[]{36, 165});
        assertEquals("skipped: no preferred 5 GHz channels available", afterSuccess());
        verify(api, never()).setAllowedChannels(any(), any());
    }

    @Test public void leavesUnsuccessfulUpdatesUntouchedAcrossBothResultConventions() throws Exception {
        assertEquals(0, SoftApChannelHook.successResult(33));
        assertEquals(0, SoftApChannelHook.successResult(34));
        assertEquals(1, SoftApChannelHook.successResult(35));
        assertEquals(1, SoftApChannelHook.successResult(36));
        assertNull(SoftApChannelHook.afterUpdate(1, SoftApChannelHook.successResult(34), args, api));
        assertNull(SoftApChannelHook.afterUpdate(0, SoftApChannelHook.successResult(36), args, api));
        verifyNoInteractions(api);
    }

    private String afterSuccess() throws Exception {
        return SoftApChannelHook.afterUpdate(1, SoftApChannelHook.successResult(36), args, api);
    }

    private static SparseIntArray channels(int... entries) {
        SparseIntArray channels = mock(SparseIntArray.class);
        when(channels.size()).thenReturn(entries.length / 2);
        for (int i = 0; i < entries.length / 2; i++) {
            when(channels.keyAt(i)).thenReturn(entries[2 * i]);
            when(channels.valueAt(i)).thenReturn(entries[2 * i + 1]);
        }
        return channels;
    }
}
