package com.jack.bytejudge.user.message.config;

import com.jack.bytejudge.user.message.application.MessageQuery;
import com.jack.bytejudge.user.message.application.MessageService;
import com.jack.bytejudge.user.message.application.port.MessageRepository;
import com.jack.bytejudge.user.message.infrastructure.persistence.mapper.MessageMapper;
import com.jack.bytejudge.user.message.infrastructure.persistence.repository.MybatisMessageRepository;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@MapperScan(basePackageClasses = MessageMapper.class)
public class MessageConfiguration {
    @Bean
    MessageRepository messageRepository(MessageMapper mapper) {
        return new MybatisMessageRepository(mapper);
    }

    @Bean
    MessageService messageService(MessageRepository messages) {
        return new MessageService(messages);
    }

    @Bean
    MessageQuery messageQuery(MessageRepository messages) {
        return new MessageQuery(messages);
    }
}
