package com.scare.backend.domain.auth.mail;

import com.scare.backend.global.error.ApiException;
import com.scare.backend.global.error.ErrorCode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

/** Explicit real SMTP opt-in. Spring Boot binds the SMTP connection and credentials. */
@Configuration(proxyBeanMethods = false)
@Profile("smtp")
public class SmtpDeliveryConfiguration {
    @Bean
    public EmailCodeDelivery realSmtpEmailCodeDelivery(JavaMailSender sender,
            @Value("${scare.mail.from}") String from) {
        if (from.isBlank()) throw new IllegalArgumentException("SMTP_FROM is required");
        return PasswordRecoveryEmail.withRecovery((email, code, lifetime) -> {
            var message = new SimpleMailMessage();
            message.setFrom(from);
            message.setTo(email);
            message.setSubject("S-care 이메일 인증");
            message.setText("S-care 회원가입 인증 코드: " + code + "\n유효시간: "
                    + lifetime.toMinutes() + "분. 앱에서 인증을 완료해 주세요.");
            try {
                sender.send(message);
            } catch (MailException exception) {
                throw new ApiException(ErrorCode.EMAIL_DELIVERY_FAILED);
            }
        }, sender, from);
    }
}
