package com.padle.core.integrations.vouchers;

import com.padle.core.application.vouchers.VoucherAwards.Document;
import com.padle.core.application.vouchers.VoucherStore;
import org.springframework.context.MessageSource;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.text.NumberFormat;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Objects;

@Component
public class VoucherPng implements VoucherStore.Renderer {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final Color INK = new Color(0x102E28);
    private static final Color PAPER = new Color(0xFAF9F1);
    private final MessageSource messages;

    public VoucherPng(MessageSource messages) {
        this.messages = messages;
    }

    private String text(String key, String language) {
        return messages.getMessage("prize.card." + key, null, Locale.forLanguageTag(language));
    }

    @Override
    public String terms(String language) {
        return String.join("\n", text("shop", language), text("contact", language),
                text("pickup", language), text("personal", language));
    }

    @Override
    public String instructions(String language, boolean threeMonths) {
        String text = messages.getMessage("prize.order.instructions", new Object[] {
                "https://www.sixtypadel.com",
                "https://listado.mercadolibre.com.ar/tienda/hws-hollywood-store/#global_position=1",
                "https://wa.me/5491128070554",
                "https://maps.app.goo.gl/2doiKJ8amZK6aY6QA?g_st=ipc"
        }, Locale.forLanguageTag(language));
        return threeMonths ? text + " " + text("duration", language) : text;
    }

    @Override
    public byte[] render(Document doc) {
        var image = new BufferedImage(1440, 900, BufferedImage.TYPE_INT_RGB);
        var g = image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            paint(g, doc);
            var out = new ByteArrayOutputStream();
            ImageIO.write(image, "png", out);
            return out.toByteArray();
        } catch (IOException error) {
            throw new UncheckedIOException(error);
        } finally {
            g.dispose();
        }
    }

    private void paint(Graphics2D g, Document doc) {
        var line = doc.line();
        var winner = line.winner();
        var event = doc.snapshot().podium();
        var lang = line.language();
        var accent = new Color(winner.place() == 1 ? 0xD6F763 : 0xAFE6F4);
        g.setColor(INK);
        g.fillRect(0, 0, 1440, 900);
        g.setColor(new Color(0x225347));
        g.setStroke(new BasicStroke(4));
        for (int i = 0; i < 6; i++) g.drawOval(930 + i * 32, -350 + i * 32, 900 - i * 64, 900 - i * 64);
        g.setColor(PAPER);
        draw(g, "1-PADEL    /    SIXTY × HWS", 64, 82, 640, 38);
        g.setColor(accent);
        draw(g, text("place" + winner.place(), lang), 990, 82, 400, 38);
        draw(g, winner.name(), 64, 215, 1310, 80);
        g.setColor(PAPER);
        draw(g, event.name() + "  ·  " + Objects.toString(event.category(), ""), 64, 291, 1300, 42);
        draw(g, Objects.toString(event.club(), "") + "  /  " + DATE.format(event.date()), 64, 348, 1300, 35);
        g.setColor(accent);
        g.fillRect(0, 399, 1440, 184);
        g.setColor(INK);
        var format = NumberFormat.getNumberInstance(Locale.forLanguageTag("es-AR"));
        draw(g, "ARS " + format.format(line.amount()), 64, 523, 785, 96);
        draw(g, text("until", lang), 930, 469, 440, 32);
        draw(g, DATE.format(doc.snapshot().expires()), 930, 537, 440, 61);
        g.setColor(PAPER);
        g.fillRect(0, 583, 1440, 317);
        g.setColor(INK);
        int y = 636;
        for (String rule : doc.terms().lines().toList()) {
            draw(g, rule, 64, y, 1310, 33);
            y += 47;
        }
        draw(g, doc.code() == null ? text("draft", lang) : "№ " + doc.code(), 64, 850, 950, 30);
        draw(g, DATE.format(doc.snapshot().issued()), 1120, 850, 266, 30);
    }

    private void draw(Graphics2D g, String value, int x, int y, int width, int size) {
        var font = new Font(Font.SANS_SERIF, Font.BOLD, size);
        var measure = g.getFontMetrics(font).stringWidth(value);
        g.setFont(measure > width ? font.deriveFont((float) size * width / measure) : font);
        g.drawString(value, x, y);
    }
}
