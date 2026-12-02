package com.scare.backend.domain.auth.mail;

import com.scare.backend.global.error.ApiException;
import com.scare.backend.global.error.ErrorCode;
import java.time.Duration;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

final class PasswordRecoveryEmail {
    private PasswordRecoveryEmail() {}

    static EmailCodeDelivery withRecovery(EmailCodeDelivery signup, JavaMailSender sender, String from) {
        return new EmailCodeDelivery() {
            @Override public void send(String email, String code, Duration lifetime) {
                signup.send(email, code, lifetime);
            }

            @Override public void sendPasswordRecovery(String email, String code, Duration lifetime) {
                var message = new SimpleMailMessage();
                message.setFrom(from);
                message.setTo(email);
                message.setSubject("S-care 비밀번호 재설정");
                message.setText("비밀번호 재설정 코드: " + code + "\n요청 후 " + lifetime.toMinutes()
                        + "분 이내에 앱에 입력해 주세요. 본인이 요청하지 않았다면 이 메일을 무시해 주세요.");
                try { sender.send(message); }
                catch (MailException failure) { throw new ApiException(ErrorCode.EMAIL_DELIVERY_FAILED); }
            }
        };
    }
}
