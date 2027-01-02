package com.padle.core.application.vouchers;

import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.notification.EmailDelivery;
import com.padle.core.application.telegram.PlayerTelegramApi;
import com.padle.core.application.telegram.PlayerTelegramConnections;
import com.padle.core.application.telegram.PlayerTelegramDelivery;

import java.util.Optional;

import static com.padle.core.application.vouchers.VoucherAwards.Document;
import static com.padle.core.application.vouchers.VoucherLog.*;

public final class VoucherChannels {
    public record Settings(boolean telegram, boolean reminders, boolean email) {}
    public record Contact(Optional<Long> chat, String phone, String email) {
        static final Contact NONE = new Contact(Optional.empty(), null, null);
    }
    public record Result(State state, Long messageId, boolean blocked) {}
    public interface Messages { String reminder(Document document); }

    private final PlayerProfiles profiles;
    private final PlayerTelegramConnections connections;
    private final PlayerTelegramDelivery.Access access;
    private final PlayerTelegramDelivery telegram;
    private final PlayerTelegramApi api;
    private final EmailDelivery mail;
    private final Settings settings;
    private final VoucherLog log;
    private final Messages messages;

    public VoucherChannels(PlayerProfiles profiles, PlayerTelegramConnections connections,
                           PlayerTelegramDelivery.Access access, PlayerTelegramDelivery telegram,
                           PlayerTelegramApi api, EmailDelivery mail, Settings settings,
                           VoucherLog log, Messages messages) {
        this.profiles = profiles;
        this.connections = connections;
        this.access = access;
        this.telegram = telegram;
        this.api = api;
        this.mail = mail;
        this.settings = settings;
        this.log = log;
        this.messages = messages;
    }

    public Settings settings() { return settings; }

    Contact contact(long tournament, Long player) {
        if (player == null) return Contact.NONE;
        var profile = profiles.findById(player).filter(p -> p.activo() && !p.isGuestAccount());
        if (profile.isEmpty() || profiles.isMerged(player)) return Contact.NONE;
        var person = profile.get();
        var preference = connections.preference(player);
        String phone = person.telefono();
        String digits = phone == null ? "" : phone.replaceAll("[ ()+.-]", "");
        boolean privateBot = settings.telegram() && api.available() && access.allowsEvent(tournament)
                && access.allowsPlayer(player) && preference != PlayerTelegramConnections.Preference.WHATSAPP;
        Optional<Long> chat = privateBot ? connections.connection(player).filter(c -> c.enabled() && c.playerId() == player
                && c.chatId() > 0 && c.chatId() == c.userId()).map(PlayerTelegramConnections.Connection::chatId)
                : Optional.empty();
        String email = person.email();
        boolean permitted = settings.email() && settings.reminders() && person.emailConfirmado() && email != null
                && email.matches("[^\\s@,;<>]+@[^\\s@,;<>]+[.][^\\s@,;<>]+") && log.permitted(player, email);
        return new Contact(chat, digits.matches("[1-9][0-9]{7,14}") && preference != PlayerTelegramConnections.Preference.TELEGRAM
                ? digits : null, permitted ? email : null);
    }

    Result deliver(Channel channel, Document doc, Contact recipient, String caption, byte[] png) {
        String body = png == null ? messages.reminder(doc) : caption;
        if (channel == Channel.EMAIL) {
            mail.sendText(recipient.email(), "1-Padel · Sixty/HWS", body);
            return new Result(State.SENT, null, false);
        }
        var sent = telegram.sendPersonal(doc.snapshot().podium().tournament(), doc.line().winner().playerId(),
                recipient.chat().orElseThrow(), body, png);
        return switch (sent.state()) {
            case "SENT" -> new Result(sent.messageId() == null ? State.UNKNOWN : State.SENT, sent.messageId(), false);
            case "BLOCKED" -> new Result(State.FAILED, null, true);
            case "FAILED" -> new Result(State.FAILED, null, false);
            default -> new Result(State.UNKNOWN, null, false);
        };
    }
}
