package com.padle.core.padelcoreservice.service;

import com.padle.core.web.player.PublicPlayerDirectory;

import com.padle.core.web.admin.AdminPlayerDirectory;

import com.padle.core.application.identity.PlayerDirectory;
import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.padelcoreservice.annotation.Timed;
import com.padle.core.padelcoreservice.dto.PlayerPage;
import com.padle.core.padelcoreservice.dto.PlayerResponseDto;
import com.padle.core.padelcoreservice.mapper.PlayerMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.Set;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PlayerDirectoryService implements AdminPlayerDirectory, PublicPlayerDirectory {

    private final PlayerDirectory directory;
    private final PlayerProfiles profiles;
    private final PlayerMapper playerMapper;

    @Timed(name = "player.directory.page.time")
    public PlayerPage obtenerTodosJugadores(String page, String size, List<String> sort) {
        var result = directory.page(page, size, sort);
        return PlayerPage.of(result, result.content().stream().map(playerMapper::toResponse).toList());
    }

    public PlayerResponseDto obtenerJugadorPorId(Long id) {
        return profiles.findById(id).map(playerMapper::toResponse)
                .orElseThrow(() -> new IllegalArgumentException("Jugador no encontrado con ID: " + id));
    }

    public PlayerResponseDto obtenerJugadorPorEmail(String email) {
        return profiles.findByEmail(email).map(playerMapper::toResponse)
                .orElseThrow(() -> new IllegalArgumentException("Jugador no encontrado con email: " + email));
    }

    public Set<Long> getPlayerIdsWithRegistrations() {
        return directory.playerIdsWithRegistrations();
    }

    public List<PlayerResponseDto> getAllPlayers() {
        return directory.newestFirst(Optional.empty()).stream().map(playerMapper::toResponse).toList();
    }

    public List<PlayerResponseDto> getPlayersForOwner(long ownerId) {
        return directory.newestFirst(Optional.of(ownerId)).stream().map(playerMapper::toResponse).toList();
    }

    public List<PlayerResponseDto> searchPartnerCandidates(String query, Long tournamentId, Long excludeId) {
        return directory.partnerCandidates(query, tournamentId, excludeId,
                        extractPhoneDigits(query), query.replace("@", ""))
                .stream().map(playerMapper::toResponse).toList();
    }

    // Цифры запроса для поиска по телефону в разных форматах (+54, пробелы, тире, скобки).
    // Пустая строка (не null — ветка в searchPartnerCandidates сравнивает с ''), если цифр
    // меньше 4: короткий фрагмент иначе совпал бы с любым телефоном в базе. Если цифр больше
    // 10 — оставляем только последние 10 (как PlayerDuplicatesAuditService): сравниваем по
    // "национальному" хвосту номера, чтобы код страны/мобильный префикс не мешал сопоставить
    // разные форматы одного и того же номера.
    private static String extractPhoneDigits(String query) {
        String digits = query.replaceAll("\\D", "");
        if (digits.length() < 4) {
            return "";
        }
        return digits.length() > 10 ? digits.substring(digits.length() - 10) : digits;
    }

    public List<PlayerResponseDto> searchActivePlayers(String query) {
        return directory.activePlayers(query, 20).stream().map(playerMapper::toResponse).toList();
    }
}
