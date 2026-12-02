package com.scare.backend.domain.auth;

import com.scare.backend.domain.auth.mail.*;
import com.scare.backend.global.error.ApiException;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class MailpitDeliveryTests {
    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(EmailVerificationProperties.class)
    static class PolicyConfiguration {}

    private ApplicationContextRunner policy(String... values) {
        return new ApplicationContextRunner().withUserConfiguration(PolicyConfiguration.class)
                .withInitializer(new ConfigDataApplicationContextInitializer()).withPropertyValues(values);
    }

    @Test
    void defaultsPreserveLocalConsoleAndDemoEnablesFiveMinutesAndThirtySeconds() {
        policy("spring.profiles.active=h2").run(context -> {
            var policy = context.getBean(EmailVerificationProperties.class);
            assertThat(policy.codeLifetime()).isEqualTo(Duration.ofMinutes(5));
            assertThat(policy.resendCooldownEnabled()).isFalse();
        });
        policy("spring.profiles.active=h2,mailpit-demo").run(context -> {
            var policy = context.getBean(EmailVerificationProperties.class);
            assertThat(policy.codeLifetime()).isEqualTo(Duration.ofMinutes(5));
            assertThat(policy.resendCooldown()).isEqualTo(Duration.ofSeconds(30));
            assertThat(policy.resendCooldownEnabled()).isTrue();
        });
        policy("EMAIL_CODE_LIFETIME=2m", "EMAIL_RESEND_COOLDOWN=15s",
                "spring.profiles.active=h2,mailpit-demo").run(context -> {
            var policy = context.getBean(EmailVerificationProperties.class);
            assertThat(policy.codeLifetime()).isEqualTo(Duration.ofMinutes(2));
            assertThat(policy.resendCooldown()).isEqualTo(Duration.ofSeconds(15));
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"code-lifetime=0s", "code-lifetime=-1s", "resend-cooldown=0s", "resend-cooldown=-2m"})
    void nonpositiveDurationsFailAtStartup(String value) {
        policy("scare.email-verification." + value).run(context -> assertThat(context).hasFailed());
    }

    @Test
    void demoSelectsOnlySmtpAndIgnoresExternalSpringMailOverrides() {
        new ApplicationContextRunner().withUserConfiguration(MailpitDeliveryConfiguration.class,
                ConsoleEmailCodeDelivery.class)
                .withPropertyValues("spring.profiles.active=mailpit-demo", "spring.mail.host=smtp.example.com",
                        "spring.mail.port=587", "spring.mail.properties.mail.debug=true")
                .run(context -> {
                    assertThat(context).hasSingleBean(EmailCodeDelivery.class);
                    assertThat(context).doesNotHaveBean(ConsoleEmailCodeDelivery.class);
                    var sender = (JavaMailSenderImpl) context.getBean(JavaMailSender.class);
                    assertThat(sender.getHost()).isEqualTo("127.0.0.1");
                    assertThat(sender.getPort()).isEqualTo(1025);
                    assertThat(sender.getJavaMailProperties()).containsEntry("mail.debug", "false")
                            .containsEntry("mail.smtp.connectiontimeout", "3000")
                            .containsEntry("mail.smtp.timeout", "3000")
                            .containsEntry("mail.smtp.writetimeout", "3000");
                });
    }

    @Test
    void rejectsExternalSmtpTargetAtStartup() {
        new ApplicationContextRunner().withUserConfiguration(MailpitDeliveryConfiguration.class)
                .withPropertyValues("spring.profiles.active=mailpit-demo", "scare.mailpit.host=smtp.example.com")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void messageContainsPurposeCodeAndLifetimeAndErrorsContainNoMailContent() {
        JavaMailSender sender = mock(JavaMailSender.class);
        EmailCodeDelivery delivery = new MailpitDeliveryConfiguration().smtpEmailCodeDelivery(sender);
        delivery.send("demo@example.com", "123456", Duration.ofMinutes(5));
        var message = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(sender).send(message.capture());
        assertThat(message.getValue().getTo()).containsExactly("demo@example.com");
        assertThat(message.getValue().getText()).contains("S-care", "123456", "PT5M");
        doThrow(new MailSendException("Sensitive SMTP message 123456")).when(sender).send(any(SimpleMailMessage.class));
        assertThatThrownBy(() -> delivery.send("demo@example.com", "123456", Duration.ofMinutes(5)))
                .isInstanceOfSatisfying(ApiException.class, exception -> {
                    assertThat(exception.getCode()).isEqualTo("EMAIL_DELIVERY_FAILED");
                    assertThat(exception.getMessage()).doesNotContain("123456");
                    assertThat(exception.getCause()).isNull();
                });
    }
}
