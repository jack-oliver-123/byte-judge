package com.jack.bytejudge.user.message;

import com.jack.bytejudge.user.config.WebErrorAdvice;
import com.jack.bytejudge.user.message.application.MessageService;
import com.jack.bytejudge.user.message.application.port.MessageRepository;
import com.jack.bytejudge.user.message.domain.ContestEvent;
import com.jack.bytejudge.user.message.interfaces.internal.ContestMessageController;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ContestDeliveryTest {
    private static final String KEY = "only-for-contest-notifications-test";
    private static final String BODY = """
            {"recipientId":"42","eventType":"REGISTERED","contestId":"7","objectRevision":"1"}
            """;
    private final MessageRepository repository = mock(MessageRepository.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(
            new ContestMessageController(new MessageService(repository), KEY))
            .setControllerAdvice(new WebErrorAdvice()).build();

    @Test
    void onlyContestMayDeliverAndTheSenderCannotInjectContent() throws Exception {
        send("gateway", KEY, BODY, 403, 40300);
        send("contest", "wrong", BODY, 403, 40300);
        send("contest", KEY, BODY.replace("}", ",\"targetPath\":\"//evil\"}"), 400, 40000);
        send("contest", KEY, BODY.replace("REGISTERED", "UNKNOWN"), 400, 40000);
        send("contest", KEY, BODY.replace("\"42\"", "42"), 400, 40000);
        send("contest", KEY, BODY.replace("\"7\"", "\"0\""), 400, 40000);
        verifyNoInteractions(repository);
        send("contest", KEY, BODY, 404, 40400);
        when(repository.recipientExists(42)).thenReturn(true);
        for (String kind : new String[]{"REGISTERED", "RESCHEDULED", "CANCELLED", "SETTLED", "REJUDGED"}) {
            send("contest", KEY, BODY.replace("REGISTERED", kind), 200, 0);
            verify(repository).deliver(42, ContestEvent.valueOf(kind), 7, 1);
        }
    }

    private void send(String caller, String key, String body, int http, int code) throws Exception {
        mvc.perform(post("/internal/v1/contest-messages").contentType("application/json")
                        .header("X-Internal-Service", caller).header("X-Internal-Credential", key).content(body))
                .andExpect(status().is(http)).andExpect(jsonPath("$.code").value(code));
    }
}
