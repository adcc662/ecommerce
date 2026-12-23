package com.example.ecommerce.service.impl;

import com.example.ecommerce.service.EmailService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.web.util.UriComponentsBuilder;

@Slf4j
@Service
public class SmtpEmailService implements EmailService {

    private final JavaMailSender mailSender;
    private final String from;
    private final String passwordResetUrl;

    private final String emailVerificationUrl;

    public SmtpEmailService(JavaMailSender mailSender,
                            @Value("${app.mail.from}") String from,
                            @Value("${app.password-reset.url}") String passwordResetUrl,
                            @Value("${app.email-verification.url}") String emailVerificationUrl) {
        this.mailSender = mailSender;
        this.from = from;
        this.passwordResetUrl = passwordResetUrl;
        this.emailVerificationUrl = emailVerificationUrl;
    }

    /**
     * Async so the forgot-password response takes the same time whether or not the email exists,
     * and a slow or broken SMTP server never fails the request.
     */
    @Async
    @Override
    public void sendPasswordResetEmail(String to, String token) {
        send("password reset", to, "Reset your password", """
                We received a request to reset your password.

                Open this link to choose a new one (it expires in 30 minutes and works once):
                %s

                If you did not ask for this, you can ignore this email.
                """.formatted(link(passwordResetUrl, token)));
    }

    @Async
    @Override
    public void sendVerificationEmail(String to, String token) {
        send("verification", to, "Verify your email", """
                Confirm this email address to finish setting up your account.

                Open this link (it expires in 24 hours and works once):
                %s

                If you did not create an account, you can ignore this email.
                """.formatted(link(emailVerificationUrl, token)));
    }

    private static String link(String page, String token) {
        return UriComponentsBuilder.fromUriString(page)
                .queryParam("token", token)
                .build()
                .toUriString();
    }

    private void send(String kind, String to, String subject, String text) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(to);
        message.setSubject(subject);
        message.setText(text);

        try {
            mailSender.send(message);
        } catch (MailException ex) {
            log.error("Could not send {} email: {}", kind, ex.getMessage());
        }
    }
}
