package com.scare.backend.domain.auth.mail;

import com.scare.backend.global.error.ApiException;
import com.scare.backend.global.error.ErrorCode;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;

@Configuration(proxyBeanMethods = false)
@Profile("mailpit-demo & !smtp")
public class MailpitDeliveryConfiguration {
    @Bean
    public JavaMailSender mailpitSender(@Value("${scare.mailpit.host:127.0.0.1}") String host) {
        // Do not use ambient spring.mail.*, JNDI, credentials, or external SMTP fallbacks.
        if (!Set.of("127.0.0.1", "mailpit").contains(host)) {
            throw new IllegalArgumentException("scare.mailpit.host must be 127.0.0.1 or mailpit");
        }
        JavaMailSenderImpl sender = new JavaMailSenderImpl();
        sender.setHost(host);
        sender.setPort(1025);
        sender.setProtocol("smtp");
        sender.setDefaultEncoding("UTF-8");
        var properties = sender.getJavaMailProperties();
        properties.setProperty("mail.smtp.connectiontimeout", "3000");
        properties.setProperty("mail.smtp.timeout", "3000");
        properties.setProperty("mail.smtp.writetimeout", "3000");
        properties.setProperty("mail.smtp.auth", "false");
        properties.setProperty("mail.smtp.starttls.enable", "false");
        properties.setProperty("mail.debug", "false");
        return sender;
    }

    @Bean
    public EmailCodeDelivery smtpEmailCodeDelivery(JavaMailSender mailpitSender) {
        return PasswordRecoveryEmail.withRecovery((email, code, lifetime) -> {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom("no-reply@scare.example");
            message.setTo(email);
            message.setSubject("S-care 이메일 인증");
            message.setText("S-care 회원가입 이메일 인증 코드: " + code
                    + "\n유효시간: " + lifetime.toSeconds() + "초 (" + lifetime
                    + ", 발송 완료 후). 시간 내 앱에 입력해 주세요.");
            try {
                mailpitSender.send(message);
            } catch (MailException exception) {
                // SMTP errors can contain the original message. Never log or expose that exception.
                throw new ApiException(ErrorCode.EMAIL_DELIVERY_FAILED);
            }
        }, mailpitSender, "no-reply@scare.example");
    }
}
