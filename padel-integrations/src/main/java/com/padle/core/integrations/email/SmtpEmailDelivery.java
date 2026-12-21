package com.padle.core.integrations.email;

import com.padle.core.application.identity.PlayerIdentity;
import com.padle.core.application.notification.EmailDelivery;
import jakarta.mail.MessagingException;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;

public final class SmtpEmailDelivery implements EmailDelivery {
    private final JavaMailSender sender;
    private final SpringTemplateEngine templates;
    private final String from;
    private final String baseUrl;
    private final String supportAddress;

    public SmtpEmailDelivery(JavaMailSender sender, SpringTemplateEngine templates, String from,
                             String baseUrl, String supportAddress) {
        this.sender = sender;
        this.templates = templates;
        this.from = from;
        this.baseUrl = baseUrl.replaceFirst("/+$", "");
        this.supportAddress = supportAddress;
    }

    @Override
    public String render(String template, Locale locale, Map<String, Object> variables) {
        var context = new Context(locale);
        context.setVariable("baseUrl", baseUrl);
        context.setVariable("terminosUrl", baseUrl + "/terminos");
        context.setVariable("privacidadUrl", baseUrl + "/privacidad");
        context.setVariable("contactoUrl", "mailto:" + supportAddress);
        context.setVariables(variables);
        return templates.process(template, context);
    }

    @Override
    public void sendHtml(String recipient, String subject, String body) {
        if (recipient == null || recipient.isBlank() || PlayerIdentity.isGuestEmail(recipient)) {
            return;
        }

        try {
            var message = sender.createMimeMessage();
            var helper = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());
            helper.setFrom(from);
            helper.setTo(recipient);
            helper.setSubject(subject);
            helper.setText(body, true);
            sender.send(message);
        } catch (MessagingException | MailException | IllegalArgumentException exception) {
            throw new Failure(exception);
        }
    }

    @Override
    public void sendText(String recipient, String subject, String body) {
        var message = new SimpleMailMessage();
        message.setFrom(from);
        message.setTo(recipient);
        message.setSubject(subject);
        message.setText(body);
        try {
            sender.send(message);
        } catch (MailException | IllegalArgumentException exception) {
            throw new Failure(exception);
        }
    }
}
