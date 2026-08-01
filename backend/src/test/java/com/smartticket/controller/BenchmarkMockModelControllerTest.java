package com.smartticket.controller;

import com.smartticket.ai.mock.BenchmarkMockMode;
import com.smartticket.ai.mock.MockModelFaultRegistry;
import com.smartticket.dto.BenchmarkMockModelPolicyDTO;
import com.smartticket.entity.ModelConfig;
import com.smartticket.factory.AiModelFactory;
import com.smartticket.properties.BenchmarkMockProperties;
import com.smartticket.service.AdminAccessService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

class BenchmarkMockModelControllerTest {

    private final AdminAccessService adminAccessService = mock(AdminAccessService.class);
    private final BenchmarkMockModelController controller = new BenchmarkMockModelController();

    @BeforeEach
    void setUp() {
        BenchmarkMockProperties properties = new BenchmarkMockProperties();
        MockModelFaultRegistry registry = new MockModelFaultRegistry(properties);
        AiModelFactory factory = new AiModelFactory();
        ReflectionTestUtils.setField(factory, "mockModelFaultRegistry", registry);
        ModelConfig config = new ModelConfig();
        config.setModelId("fault-injection");
        config.setType("mock");
        factory.addModel(config);

        ReflectionTestUtils.setField(controller, "faultRegistry", registry);
        ReflectionTestUtils.setField(controller, "adminAccessService", adminAccessService);
        ReflectionTestUtils.setField(controller, "aiModelFactory", factory);
    }

    @Test
    void adminCanSwitchLoadedMockWithoutReplacingIt() {
        BenchmarkMockModelPolicyDTO dto = new BenchmarkMockModelPolicyDTO();
        dto.setMode(BenchmarkMockMode.FAILURE);
        dto.setFailureRate(1.0);
        dto.setFailAfterTokens(0);

        var updated = controller.update("fault-injection", dto).getData();
        var queried = controller.get("fault-injection").getData();

        assertEquals(BenchmarkMockMode.FAILURE, updated.getMode());
        assertEquals(1.0, queried.getFailureRate());
        verify(adminAccessService, times(2)).requireAdmin();
    }
}
