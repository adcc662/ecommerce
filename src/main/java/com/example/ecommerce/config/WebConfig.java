package com.example.ecommerce.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.http.converter.HttpMessageConverters;
import org.springframework.http.converter.yaml.JacksonYamlHttpMessageConverter;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/** The API speaks JSON only, whatever formats the libraries on the classpath could add. */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    @Override
    public void configureMessageConverters(HttpMessageConverters.ServerBuilder builder) {
        // The API docs bring a YAML library, and Spring would offer YAML on every endpoint
        builder.configureMessageConvertersList(converters ->
                converters.removeIf(JacksonYamlHttpMessageConverter.class::isInstance));
    }
}
