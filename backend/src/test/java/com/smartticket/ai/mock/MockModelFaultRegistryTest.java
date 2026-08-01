package com.smartticket.ai.mock;

import com.smartticket.properties.BenchmarkMockProperties;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MockModelFaultRegistryTest {

    @Test
    void isolatesPolicySeedAndSequenceByModelId() {
        BenchmarkMockProperties properties = new BenchmarkMockProperties();
        BenchmarkMockProperties.StreamingModel defaultPolicy = new BenchmarkMockProperties.StreamingModel();
        defaultPolicy.setFailureRate(0.0);
        defaultPolicy.setSeed(11L);
        properties.getModels().put("default", defaultPolicy);
        BenchmarkMockProperties.StreamingModel faultPolicy = new BenchmarkMockProperties.StreamingModel();
        faultPolicy.setFailureRate(1.0);
        faultPolicy.setSeed(22L);
        properties.getModels().put("fault-injection", faultPolicy);
        MockModelFaultRegistry registry = new MockModelFaultRegistry(properties);

        assertEquals(1L, registry.nextInvocation("default").requestNumber());
        assertEquals(1L, registry.nextInvocation("fault-injection").requestNumber());
        assertEquals(BenchmarkMockMode.HEALTHY, registry.get("default").mode());
        assertEquals(BenchmarkMockMode.FAILURE, registry.get("fault-injection").mode());
        assertNotEquals(registry.get("default").policy().seed(),
                registry.get("fault-injection").policy().seed());
    }

    @Test
    void runtimeSwitchPreservesSequenceAndResetRestoresConfiguredPolicy() {
        BenchmarkMockProperties properties = new BenchmarkMockProperties();
        MockModelFaultRegistry registry = new MockModelFaultRegistry(properties);
        registry.nextInvocation("primary");

        MockModelFaultRegistry.ModelState failed = registry.update("primary", new MockModelFaultRegistry.PolicyPatch(
                BenchmarkMockMode.FAILURE, null, null, null, null, 2,
                150L, null, null, 99L, null));

        assertEquals(BenchmarkMockMode.FAILURE, failed.mode());
        assertEquals(1.0, failed.policy().failureRate());
        assertEquals(2, failed.policy().failAfterTokens());
        assertEquals(150L, failed.policy().additionalDelayMs());
        assertEquals(1L, failed.requestSequence());
        assertTrue(failed.runtimeModified());

        MockModelFaultRegistry.ModelState healthy = registry.update("primary", new MockModelFaultRegistry.PolicyPatch(
                BenchmarkMockMode.HEALTHY, null, null, null, null, null,
                null, null, null, null, null));
        assertEquals(BenchmarkMockMode.HEALTHY, healthy.mode());
        assertEquals(1L, healthy.requestSequence());

        MockModelFaultRegistry.ModelState reset = registry.reset("primary");
        assertEquals(0L, reset.requestSequence());
        assertFalse(reset.runtimeModified());
        assertEquals(properties.getFailureRate(), reset.policy().failureRate());
    }

    @Test
    void rejectsInvalidRuntimePolicy() {
        MockModelFaultRegistry registry = new MockModelFaultRegistry(new BenchmarkMockProperties());

        assertThrows(IllegalArgumentException.class, () -> registry.update("default",
                new MockModelFaultRegistry.PolicyPatch(null, null, null, null, 1.1,
                        null, null, null, null, null, null)));
        assertThrows(IllegalArgumentException.class, () -> registry.get(" "));
    }
}
