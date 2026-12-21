package com.padle.core.padelcoreservice.controller.admin;

import com.padle.core.application.tournament.GenderFormat;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.padelcoreservice.service.TournamentAccessService;
import com.padle.core.padelcoreservice.service.ClubAccountService;
import com.padle.core.padelcoreservice.dto.TournamentDto;
import com.padle.core.padelcoreservice.exception.ResourceNotFoundException;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.padelcoreservice.model.enums.*;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.application.tournament.TournamentVisibility;
import com.padle.core.padelcoreservice.service.ClubService;
import com.padle.core.padelcoreservice.service.TournamentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

@Controller
@RequestMapping("/admin/tournaments")
@RequiredArgsConstructor
@Slf4j
public class AdminTournamentCopyController {

    private final TournamentService tournamentService;
    private final ClubService clubService;
    private final TournamentAccessService tournamentAccessService;
    private final ClubAccountService clubAccounts;

    @GetMapping("/{id}/copy")
    public String copyTournament(@PathVariable Long id, Model model,
                                 @AuthenticationPrincipal Owner owner,
                                 RedirectAttributes redirectAttributes) {
        if (owner.isAdminRole()) {
            redirectAttributes.addFlashAttribute("errorMessage", "No tienes permiso para copiar torneos");
            return "redirect:/admin/tournaments";
        }
        tournamentAccessService.assertCanManageTournament(owner, id);
        log.info("Copying tournament with id: {}", id);

        // Получаем существующий турнир
        TournamentDto sourceTournament = tournamentService.getTournamentDtoById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Tournament not found with id: " + id));

        // Создаем новый DTO с данными из исходного турнира
        TournamentDto newTournament = new TournamentDto();
        if (sourceTournament.getTipo() == TournamentType.CANCHA_ABIERTA
                && sourceTournament.getModalidad() != Modalidad.DOBLES) {
            newTournament.setCanchaBookingCopySourceId(id);
        }

        // Копируем все поля, кроме ID и дат создания/обновления
        newTournament.setClubId(sourceTournament.getClubId());
        newTournament.setNombre(sourceTournament.getNombre() + " (copia)");
        newTournament.setFechaInicio(sourceTournament.getFechaInicio());
        newTournament.setHoraInicio(sourceTournament.getHoraInicio());
        newTournament.setDuracion(sourceTournament.getDuracion());
        newTournament.setDurationMinutes(sourceTournament.getDurationMinutes());
        newTournament.setTimeZone(sourceTournament.getTimeZone());
        newTournament.setGeneroFormato(sourceTournament.getGeneroFormato());
        newTournament.setCategoriaNivel(sourceTournament.getCategoriaNivel());
        newTournament.setTipo(sourceTournament.getTipo());
        newTournament.setModalidad(sourceTournament.getModalidad());
        newTournament.setCupoMax(sourceTournament.getCupoMax());
        newTournament.setPrecio(sourceTournament.getPrecio());
        newTournament.setMoneda(sourceTournament.getMoneda());
        newTournament.setDeadlineCancelacion(sourceTournament.getDeadlineCancelacion());
        newTournament.setInfoDetallada(sourceTournament.getInfoDetallada());
        newTournament.setContactoOrganizador(sourceTournament.getContactoOrganizador());
        newTournament.setOrganizerName(sourceTournament.getOrganizerName());
        newTournament.setOrganizerPhone(sourceTournament.getOrganizerPhone());
        newTournament.setOrganizerCountry(sourceTournament.getOrganizerCountry());
        newTournament.setOrganizerContactOriginal(sourceTournament.getOrganizerContactOriginal());
        newTournament.setOrganizerContact(sourceTournament.getOrganizerContact());
        newTournament.setFaqUrl(sourceTournament.getFaqUrl());
        newTournament.setVisibilidad(sourceTournament.getVisibilidad());
        newTournament.setMostrarParticipantes(sourceTournament.getMostrarParticipantes());

        // Устанавливаем статус по умолчанию для нового турнира
        newTournament.setEstado(TournamentStatus.REGISTRO_ABIERTO);

        // Добавляем данные в модель
        model.addAttribute("tournament", newTournament);
        model.addAttribute("clubs", clubAccounts.availableClubs(owner));
        model.addAttribute("genderFormats", GenderFormat.values());
        // Legacy-значение исходного турнира сохраняется в копии (не пропадает из <select>),
        // но другие legacy-значения не предлагаются.
        model.addAttribute("niveles", Nivel.forTournamentForm(Nivel.parseOrNull(sourceTournament.getCategoriaNivel())));
        model.addAttribute("tournamentTypes", TournamentType.values());
        model.addAttribute("modalidades", Modalidad.values());
        model.addAttribute("tournamentStatuses", TournamentStatus.values());
        model.addAttribute("visibilidades", TournamentVisibility.values());

        // Добавляем флаг, что это копирование (для отображения в заголовке)
        model.addAttribute("isCopy", true);
        // Клубному аккаунту статус всё равно переопределяется — не показываем поле
        model.addAttribute("isClubAdmin", owner.isClubAdmin());

        // ИСПРАВЛЕНО: правильный путь к шаблону
        return "admin/tournaments/form";
    }
}
