package com.nexbytex.nxcode.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Saved AI intent is only operational when a registered provider is ready. */
public class AiAvailabilityTest {

    @Test
    public void disabledWinsEvenWhenAProviderIsReady() {
        AiProviderRegistry registry = registryWith(
                AiTestFakes.FakeProvider.completing("local.ondevice"));

        AiAvailability availability = AiAvailability.evaluate(
                false, registry, "local.ondevice");

        assertEquals(AiAvailability.State.DISABLED, availability.getState());
        assertFalse(availability.isReady());
        assertNull(availability.getProvider());
    }

    @Test
    public void emptyRegistryReportsNoProviders() {
        AiAvailability availability = AiAvailability.evaluate(
                true, new AiProviderRegistry(), "local.ondevice");

        assertEquals(AiAvailability.State.NO_PROVIDERS, availability.getState());
        assertFalse(availability.isReady());
    }

    @Test
    public void missingSelectionIsNotTreatedAsReady() {
        AiProviderRegistry registry = registryWith(
                AiTestFakes.FakeProvider.completing("local.ondevice"));

        AiAvailability availability = AiAvailability.evaluate(true, registry, "  ");

        assertEquals(AiAvailability.State.PROVIDER_NOT_SELECTED,
                availability.getState());
        assertFalse(availability.isReady());
    }

    @Test
    public void staleSelectionIsReportedAsNotFound() {
        AiProviderRegistry registry = registryWith(
                AiTestFakes.FakeProvider.completing("local.ondevice"));

        AiAvailability availability = AiAvailability.evaluate(
                true, registry, "remote.removed");

        assertEquals(AiAvailability.State.PROVIDER_NOT_FOUND,
                availability.getState());
        assertNull(availability.getProvider());
    }

    @Test
    public void registeredButUnavailableProviderIsNotReady() {
        AiTestFakes.FakeProvider provider =
                new AiTestFakes.FakeProvider("local.ondevice", false,
                        (request, observer, cancellation) -> { });
        AiAvailability availability = AiAvailability.evaluate(
                true, registryWith(provider), "local.ondevice");

        assertEquals(AiAvailability.State.PROVIDER_UNAVAILABLE,
                availability.getState());
        assertSame(provider, availability.getProvider());
        assertFalse(availability.isReady());
    }

    @Test
    public void readyProviderResolvesWithTrimmedSelection() {
        AiTestFakes.FakeProvider provider =
                AiTestFakes.FakeProvider.completing("local.ondevice");
        AiAvailability availability = AiAvailability.evaluate(
                true, registryWith(provider), " local.ondevice ");

        assertEquals(AiAvailability.State.READY, availability.getState());
        assertTrue(availability.isReady());
        assertSame(provider, availability.getProvider());
        assertEquals("local.ondevice", availability.getSelectedProviderId());
    }

    private static AiProviderRegistry registryWith(AiProvider provider) {
        AiProviderRegistry registry = new AiProviderRegistry();
        assertTrue(registry.register(provider));
        return registry;
    }
}
