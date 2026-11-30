package com.padle.core.padelcoreservice.controller.view;

import tools.jackson.databind.ObjectMapper;
import com.padle.core.padelcoreservice.dto.RankingDto;
import com.padle.core.application.ranking.RankingService;
import com.padle.core.padelcoreservice.mapper.RankingMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import java.util.List;

@Slf4j
@Controller
@RequestMapping("/ranking")
@RequiredArgsConstructor
public class RankingController {

    private final RankingService rankingService;
    private final ObjectMapper objectMapper;
    private final RankingMapper rankingMapper;

    @GetMapping
    public String verRanking(Model model) {
        if (model.containsAttribute("previewElo")) {
            return "ranking";
        }
        log.info("Accediendo a página de ranking");

        try {
            // Obtener ranking completo
            List<RankingDto> rankingCompleto = rankingMapper.toDtos(rankingService.getRankingCompleto());

            // Obtener top 10
            List<RankingDto> topRanking = rankingMapper.toDtos(rankingService.getTopRanking(10));

            // Convertir a JSON para JavaScript
            String rankingJson = objectMapper.writeValueAsString(rankingCompleto);
            String topRankingJson = objectMapper.writeValueAsString(topRanking);

            model.addAttribute("ranking", rankingCompleto);
            model.addAttribute("topRanking", topRanking);
            model.addAttribute("rankingJson", rankingJson);
            model.addAttribute("topRankingJson", topRankingJson);
            model.addAttribute("totalJugadores", rankingCompleto.size());

        } catch (Exception e) {
            log.error("Error al cargar ranking: {}", e.getMessage());
        }

        return "ranking";
    }
}
