package com.example.ecommerce.config;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

/** The API docs are for developers: on in the dev profile, off elsewhere unless API_DOCS_ENABLED says so. */
class ApiDocsPropertiesTest {

    @ParameterizedTest
    @CsvSource({"prod,,false", "prod,true,true", "dev,,true", "dev,false,false"})
    void docsAreOnOnlyInDevOrWhenAskedFor(String profile, String apiDocsEnabled, boolean on) {
        var application = new ApplicationContextRunner()
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withPropertyValues("spring.profiles.active=" + profile);
        if (apiDocsEnabled != null) {
            application = application.withPropertyValues("API_DOCS_ENABLED=" + apiDocsEnabled);
        }

        application.run(context -> {
            assertThat(context.getEnvironment().getProperty("springdoc.api-docs.enabled", Boolean.class)).isEqualTo(on);
            assertThat(context.getEnvironment().getProperty("springdoc.swagger-ui.enabled", Boolean.class)).isEqualTo(on);
        });
    }
}
