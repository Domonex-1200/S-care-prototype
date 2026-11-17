package com.scare.backend.domain.auth;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.scare.backend.domain.auth.mail.ConsoleEmailCodeDelivery;
import com.scare.backend.domain.user.EmailVerificationRepository;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.http.MediaType;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

@SpringBootTest(properties = "spring.profiles.active=h2,mailpit-demo")
class MailpitProfileIntegrationTests {
    @Autowired WebApplicationContext context;
    @Autowired EmailVerificationRepository verifications;
    @MockitoBean JavaMailSender mailpitSender;

    @Test
    void smtpSuccessAndFailureNeverExposeCodesInHttpOrLogsAndHaveNoConsoleFallback() throws Exception {
        assertTrue(context.getBeansOfType(ConsoleEmailCodeDelivery.class).isEmpty());
        var mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
        Logger root = (Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);
        var appender = new ListAppender<ILoggingEvent>();
        appender.start();
        root.addAppender(appender);
        var smtpCode = new AtomicReference<String>();
        String successEmail = UUID.randomUUID() + "@example.com";
        String failureEmail = UUID.randomUUID() + "@example.com";
        try {
            doAnswer(invocation -> {
                var message = (SimpleMailMessage) invocation.getArgument(0);
                var matcher = java.util.regex.Pattern.compile("[0-9]{6}").matcher(message.getText());
                assertTrue(matcher.find());
                smtpCode.set(matcher.group());
                return null;
            }).when(mailpitSender).send(any(SimpleMailMessage.class));
            var success = mvc.perform(post("/api/v1/auth/email/send-code").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"" + successEmail + "\"}")).andReturn().getResponse();
            assertEquals(204, success.getStatus());
            assertTrue(success.getContentAsString().isEmpty());
            assertTrue(appender.list.stream().noneMatch(event -> event.getFormattedMessage().contains(smtpCode.get())));
            doAnswer(invocation -> {
                var message = (SimpleMailMessage) invocation.getArgument(0);
                var matcher = java.util.regex.Pattern.compile("[0-9]{6}").matcher(message.getText());
                assertTrue(matcher.find());
                smtpCode.set(matcher.group());
                throw new MailSendException("SMTP returned message content: " + smtpCode.get());
            }).when(mailpitSender).send(any(SimpleMailMessage.class));
            var failure = mvc.perform(post("/api/v1/auth/email/send-code").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"email\":\"" + failureEmail + "\"}")).andReturn().getResponse();
            assertEquals(503, failure.getStatus());
            assertTrue(failure.getContentAsString().contains("EMAIL_DELIVERY_FAILED"));
            assertFalse(failure.getContentAsString().contains(smtpCode.get()));
            assertTrue(appender.list.stream().noneMatch(event -> event.getFormattedMessage().contains(smtpCode.get())));
            assertTrue(verifications.findFirstByEmailOrderByIdDesc(failureEmail).isEmpty());
            verify(mailpitSender, times(2)).send(any(SimpleMailMessage.class));
        } finally {
            root.detachAppender(appender);
            appender.stop();
        }
    }
}
