package com.jack.bytejudge.submission.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;

/** Guards that submission Java long identifiers reach JSON as exact decimal strings. */
class DecimalIdSerializationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(DecimalIdSerialization.class)
            .withConfiguration(AutoConfigurations.of(JacksonAutoConfiguration.class));

    @Test
    void longIdentifiersAreSerializedAsDecimalStrings() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            var json = context.getBean(JsonMapper.class)
                    .writeValueAsString(new Ids(9007199254740993L, 9007199254740995L));
            assertThat(json).isEqualTo("{\"boxed\":\"9007199254740993\",\"primitive\":\"9007199254740995\"}");
        });
    }

    private record Ids(Long boxed, long primitive) { }
}
