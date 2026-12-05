package com.padle.core.padelcoreservice.security;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.assertj.core.api.Assertions.assertThat;

class AccountDestinationTest {
    @ParameterizedTest
    @ValueSource(strings={"https://evil.test", "//evil.test", "/%2fevil.test", "/%252fevil.test", "/\\evil.test", "/%5cevil.test", "/%0dLocation:x", "/%25252525252fevil.test"})
    void rejectsExternalAndEncodedRedirects(String value) { assertThat(AccountDestination.safe(value)).isEmpty(); }

    @ParameterizedTest
    @ValueSource(strings={"/torneo/42#tournament-registration", "/preview/perfil", "/telegram/join", "/torneos?lang=ru"})
    void retainsInternalDestinations(String value) { assertThat(AccountDestination.safe(value)).contains(value); }

    @ParameterizedTest
    @ValueSource(strings={"/admin/tournaments/42/payments", "/admin/tournaments/king-of-court/9",
            "/tournaments/americano/admin/42", "/tournaments/team-playoff/admin/42",
            "/tournaments/team-americano/admin/42", "/admin/tournaments/42/conduct-history",
            "/tournaments/team-playoff/admin/42?lang=ru", "/tournaments/americano/admin/42?lang=es#round-2"})
    void returnsToManagementPagesWithoutOpeningExternalRedirects(String value) {
        assertThat(AccountDestination.sessionManagementPage(value)).contains(value);
        assertThat(AccountDestination.sessionManagementPage("//evil.test/admin/42")).isEmpty();
        assertThat(AccountDestination.sessionManagementPage("/%2fadmin/42")).isEmpty();
    }
    @ParameterizedTest
    @ValueSource(strings={"/telegram/join?next=evil", "/telegram/join/", "/telegram/join#token=x", "https://example.test/telegram/join"})
    void onlyCanonicalSiteJoinSurvivesLoginFailure(String value) {
        assertThat(AccountDestination.telegramConnect(value)).isFalse();
        assertThat(AccountDestination.telegramConnect("/telegram/join")).isTrue();
    }
    @ParameterizedTest
    @ValueSource(strings={"/community/asado", "/community/asado?lang=ru", "/community/asado?lang=es", "/community/asado?lang=en"})
    void onlyCanonicalAsadoDestinationsSurviveLoginFailure(String value) {
        assertThat(AccountDestination.asadoPage(value)).isTrue();
        assertThat(AccountDestination.asadoPage("//evil.test/community/asado")).isFalse();
        assertThat(AccountDestination.asadoPage("/community/asado?next=https://evil.test")).isFalse();
        assertThat(AccountDestination.asadoPage("/community/asado?lang=ru&next=evil")).isFalse();
    }
    @ParameterizedTest
    @ValueSource(strings={"/community/awards/2026", "/community/awards/2026?lang=ru", "/community/awards/2026?lang=es", "/community/awards/2026?lang=en"})
    void yearEndReturnIsLimitedToTheCanonicalLocalPage(String value) {
        assertThat(AccountDestination.awardPage(value)).isTrue();
        assertThat(AccountDestination.awardPage("//evil.test/community/awards/2026")).isFalse();
        assertThat(AccountDestination.awardPage("/community/awards/2026?lang=ru&next=evil")).isFalse();
        assertThat(AccountDestination.awardPage("/community/awards/2026/anything")).isFalse();
    }
}
