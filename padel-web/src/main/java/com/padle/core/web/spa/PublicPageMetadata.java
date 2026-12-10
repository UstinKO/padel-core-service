package com.padle.core.web.spa;

import com.padle.core.web.clubs.PublicClubCatalog;
import com.padle.core.web.discovery.PublicDiscoveryException;
import com.padle.core.web.event.PublicEvent;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.MessageSource;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

@Component
public class PublicPageMetadata {
    private static final Pattern ENTITY_PATH = Pattern.compile("^(?:/preview)?/(torneo|clubs)(?:/([^/]+))?/?$");

    private final PublicEvent events;
    private final PublicClubCatalog clubs;
    private final MessageSource messages;
    private final String baseUrl;

    public PublicPageMetadata(PublicEvent events, PublicClubCatalog clubs, MessageSource messages,
                              @Value("${app.base-url:http://localhost:8080}") String baseUrl) {
        this.events = events;
        this.clubs = clubs;
        this.messages = messages;
        this.baseUrl = baseUrl.replaceAll("/+$", "");
    }

    public Optional<Metadata> resolve(String path, Locale locale) {
        var match = ENTITY_PATH.matcher(path);
        if (!match.matches()) {
            return Optional.empty();
        }
        var kind = match.group(1);
        try {
            return Optional.of(metadata(kind, match.group(2), locale));
        } catch (PublicDiscoveryException exception) {
            return Optional.of(notFound("CLUB_NOT_FOUND".equals(exception.getMessage()), locale));
        } catch (NumberFormatException exception) {
            return Optional.of(notFound("clubs".equals(kind), locale));
        } catch (DataAccessException exception) {
            return Optional.of(new Metadata(messages.getMessage("public.seo.unavailable", null, locale), "", "", 503));
        }
    }

    private Metadata metadata(String kind, String rawId, Locale locale) {
        if (kind.equals("clubs") && rawId == null) {
            return new Metadata(messages.getMessage("public.seo.clubs", null, locale), "", baseUrl + "/clubs", 200);
        }
        if (rawId == null) {
            return notFound(false, locale);
        }
        var id = Long.parseLong(rawId);
        if (kind.equals("torneo")) {
            var details = events.event(id);
            return new Metadata(details.event().name(), plain(details.event().description()), details.canonicalUrl(), 200);
        }
        var club = clubs.club(id);
        return new Metadata(club.getName(), plain(club.getDescription()), club.getCanonicalUrl().toString(), 200);
    }

    private Metadata notFound(boolean club, Locale locale) {
        var key = club ? "CLUB_NOT_FOUND" : "EVENT_NOT_FOUND";
        return new Metadata(messages.getMessage("public.discovery." + key, null, locale), "", "", 404);
    }

    private static String plain(String value) {
        var text = Objects.requireNonNullElse(value, "").replaceAll("<[^>]*>", " ").replaceAll("\\s+", " ").strip();
        return text.substring(0, Math.min(200, text.length()));
    }

    public record Metadata(String title, String description, String canonical, int status) {}
}
