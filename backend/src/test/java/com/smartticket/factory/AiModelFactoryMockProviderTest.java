package com.smartticket.factory;

import com.smartticket.ai.mock.MockStreamingChatModel;
import com.smartticket.ai.mock.MockModelFaultRegistry;
import com.smartticket.entity.ModelConfig;
import com.smartticket.properties.BenchmarkMockProperties;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;

class AiModelFactoryMockProviderTest {

    @Test
    void buildsMockProviderWithoutNetworkConfiguration() {
        AiModelFactory factory = new AiModelFactory();
        BenchmarkMockProperties properties = new BenchmarkMockProperties();
        ReflectionTestUtils.setField(factory, "mockModelFaultRegistry", new MockModelFaultRegistry(properties));
        ModelConfig config = new ModelConfig();
        config.setModelId("fault-injection");
        config.setType("mock");

        factory.addModel(config);

        assertInstanceOf(MockStreamingChatModel.class, factory.getModel("fault-injection"));
    }
}
