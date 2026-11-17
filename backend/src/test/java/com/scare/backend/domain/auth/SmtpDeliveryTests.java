package com.scare.backend.domain.auth;

import com.scare.backend.domain.auth.mail.*;
import com.scare.backend.global.error.ApiException;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import org.mockito.ArgumentCaptor;

class SmtpDeliveryTests {
    @Test void realSmtpTakesPrecedenceOverDemoAndNeverEnablesConsoleDelivery() {
        var sender = mock(JavaMailSender.class);
        new ApplicationContextRunner().withUserConfiguration(SmtpDeliveryConfiguration.class,
                MailpitDeliveryConfiguration.class, ConsoleEmailCodeDelivery.class)
                .withBean(JavaMailSender.class, () -> sender)
                .withPropertyValues("spring.profiles.active=smtp,mailpit-demo", "scare.mail.from=no-reply@example.test")
                .run(context -> {
                    assertThat(context).hasSingleBean(EmailCodeDelivery.class);
                    assertThat(context).doesNotHaveBean(ConsoleEmailCodeDelivery.class);
                    var delivery = context.getBean(EmailCodeDelivery.class);
                    delivery.send("member@example.test", "123456", Duration.ofMinutes(5));
                    var message = ArgumentCaptor.forClass(SimpleMailMessage.class);
                    verify(sender).send(message.capture());
                    assertThat(message.getValue().getFrom()).isEqualTo("no-reply@example.test");
                    assertThat(message.getValue().getText()).contains("123456", "5");
                });
    }

    @Test void smtpFailureDoesNotExposeOriginalMessageOrCode() {
        var sender = mock(JavaMailSender.class);
        doThrow(new MailSendException("Private message 123456")).when(sender).send(any(SimpleMailMessage.class));
        var delivery = new SmtpDeliveryConfiguration().realSmtpEmailCodeDelivery(sender, "no-reply@example.test");
        assertThatThrownBy(() -> delivery.send("member@example.test", "123456", Duration.ofMinutes(5)))
                .isInstanceOfSatisfying(ApiException.class, error -> {
                    assertThat(error.getCode()).isEqualTo("EMAIL_DELIVERY_FAILED");
                    assertThat(error.getMessage()).doesNotContain("123456");
                    assertThat(error.getCause()).isNull();
                });
    }
}
