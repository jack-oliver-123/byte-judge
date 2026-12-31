package com.jack.bytejudge.submission.config;

import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.module.SimpleModule;
import tools.jackson.databind.ser.std.ToStringSerializer;

/** Java long identifiers are emitted as decimal strings so JS never rounds past 2^53-1. */
@Configuration(proxyBeanMethods = false)
public class DecimalIdSerialization {

    @Bean
    JsonMapperBuilderCustomizer decimalIdCustomizer() {
        return builder -> {
            SimpleModule module = new SimpleModule("decimal-long-ids");
            module.addSerializer(Long.class, new ToStringSerializer(Long.class));
            module.addSerializer(Long.TYPE, new ToStringSerializer(Long.TYPE));
            builder.addModule(module);
        };
    }
}
