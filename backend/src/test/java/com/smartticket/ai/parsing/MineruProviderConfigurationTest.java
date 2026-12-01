package com.smartticket.ai.parsing;

import com.smartticket.properties.MineruProperties;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class MineruProviderConfigurationTest {
    @Test
    void providerDefaultsToSelfHostedAndAcceptsRelaxedConfigurationNames() {
        assertEquals(MineruProperties.Provider.SELF_HOSTED, new MineruProperties().getProvider());
        var values = new MapConfigurationPropertySource(Map.of(
                "rag.parsing.mineru.provider", "self-hosted",
                "rag.parsing.mineru.official.model-version", "pipeline"));
        var bound = new Binder(values).bind("rag.parsing.mineru", Bindable.of(MineruProperties.class)).get();
        assertEquals(MineruProperties.Provider.SELF_HOSTED, bound.getProvider());
        assertEquals("pipeline", bound.getOfficial().getModelVersion());
    }

    @Test
    void officialModeHasDefaultEndpointAndRequiresToken() {
        var properties = new MineruProperties(); properties.setEnabled(true);
        properties.setProvider(MineruProperties.Provider.OFFICIAL);
        assertEquals("https://mineru.net", properties.effectiveBaseUrl());
        assertThrows(IllegalArgumentException.class, properties::validate);
        properties.setApiKey("token"); assertDoesNotThrow(properties::validate);
        properties.getOfficial().setModelVersion("MinerU-HTML");
        assertThrows(IllegalArgumentException.class, properties::validate);
    }

    @Test
    void officialRejectsPartialPdfConfigurationAndSelfHostedStillRequiresBaseUrl() {
        var properties = new MineruProperties(); properties.setEnabled(true);
        assertThrows(IllegalArgumentException.class, properties::validate);
        properties.setProvider(MineruProperties.Provider.OFFICIAL); properties.setApiKey("token");
        properties.setPageRange("2-3");
        assertThrows(IllegalArgumentException.class, properties::validate);
    }

    @Test
    void springInjectsBothAdaptersAndSelectsConfiguredProvider() {
        for (var provider : MineruProperties.Provider.values()) {
            var properties = new MineruProperties();
            properties.setProvider(provider); properties.setBaseUrl("http://127.0.0.1:8000");
            new org.springframework.boot.test.context.runner.ApplicationContextRunner()
                    .withBean(MineruProperties.class, () -> properties)
                    .withBean(com.fasterxml.jackson.databind.ObjectMapper.class, com.fasterxml.jackson.databind.ObjectMapper::new)
                    .withBean(ParseJobStateStore.class, () -> org.mockito.Mockito.mock(ParseJobStateStore.class))
                    .withBean(ParsingArtifactStore.class, () -> org.mockito.Mockito.mock(ParsingArtifactStore.class))
                    .withUserConfiguration(MineruTasksClient.class, MineruOfficialClient.class,
                            MineruDocumentParsingService.class, MineruResultAdapter.class)
                    .run(context -> {
                        assertNull(context.getStartupFailure());
                        assertEquals(2, context.getBeansOfType(MineruRemoteClient.class).size());
                        var client = (MineruRemoteClient) org.springframework.test.util.ReflectionTestUtils
                                .getField(context.getBean(MineruDocumentParsingService.class), "client");
                        assertEquals(provider, client.provider());
                    });
        }
    }
}
