package com.padle.core.padelcoreservice.controller.view;

import com.padle.core.padelcoreservice.dto.PaymentManagementViewDto;
import com.padle.core.padelcoreservice.dto.PaymentUpdateDto;
import com.padle.core.padelcoreservice.model.Owner;
import com.padle.core.application.registration.PaymentMethod;
import com.padle.core.application.registration.PaymentStatus;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.padelcoreservice.service.PaymentService;
import com.padle.core.padelcoreservice.service.PaymentAttendanceWorkflow;
import com.padle.core.padelcoreservice.exception.InvalidStateException;
import org.springframework.context.i18n.LocaleContextHolder;
import com.padle.core.padelcoreservice.service.PairSettlementService;
import org.springframework.context.MessageSource;
import org.springframework.web.server.ResponseStatusException;
import com.padle.core.padelcoreservice.service.TournamentAccessService;
import com.padle.core.padelcoreservice.service.TournamentService;
import com.padle.core.padelcoreservice.service.americano.TeamPlayoffService;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.IntStream;

@Slf4j
@Controller
@RequestMapping("/admin/tournaments")
@RequiredArgsConstructor
public class PaymentManagementController {

    private final TournamentService tournamentService;
    private final PaymentService paymentService;
    private final TeamPlayoffService teamPlayoffService;
    private final TournamentAccessService tournamentAccessService;
    private final PairSettlementService pairSettlements;
    private final MessageSource messages;
    private final PaymentAttendanceWorkflow attendance;

    @GetMapping("/{tournamentId}/payments")
    public String paymentManagementPage(@PathVariable Long tournamentId, Model model,
                                        @AuthenticationPrincipal Owner owner) {
        log.info("Opening payment management page for tournament: {}", tournamentId);
        tournamentAccessService.assertCanManageTournament(owner, tournamentId);

        var tournament = tournamentService.getTournamentDtoById(tournamentId)
                .orElseThrow(() -> new RuntimeException("Tournament not found"));

        List<PaymentManagementViewDto> players = paymentService.getPaymentManagementData(tournamentId);
        if (tournament.getTipo() == TournamentType.AMERICANO_TEAMS) {
            markTeamPlayoffEligibility(tournamentId, players);
            attendance.describe(players);
            model.addAttribute("pairSettlements", pairSettlements.settlements(tournamentId));
            model.addAttribute("replacementPairs", pairSettlements.confirmedPairs(tournamentId, false));
            model.addAttribute("noShowPairs", pairSettlements.confirmedPairs(tournamentId, true));
            model.addAttribute("legacyBookers", pairSettlements.legacyBookers(tournamentId));
        }

        model.addAttribute("tournament", tournament);
        model.addAttribute("players", players);
        model.addAttribute("paymentMethods", PaymentMethod.values());
        model.addAttribute("paymentStatuses", PaymentStatus.values());
        // Детализация суммы по способу оплаты
        model.addAttribute("paymentBreakdown", paymentService.getPaymentMethodBreakdown(players));

        return "admin/tournaments/payments";
    }

    @PostMapping("/{tournamentId}/payments/pair-booker")
    public String verifyLegacyPairBooker(@PathVariable Long tournamentId, @RequestParam Long playerId,
                                        @AuthenticationPrincipal Owner owner, Locale locale, RedirectAttributes flash) {
        tournamentAccessService.assertCanManageTournament(owner, tournamentId);
        return updatePairSettlement(tournamentId, locale, flash,
                () -> pairSettlements.verifyLegacyBooker(tournamentId, playerId, owner.getId()));
    }

    @PostMapping("/{tournamentId}/payments/pair-no-show")
    public String recordPairNoShow(@PathVariable Long tournamentId, @RequestParam UUID bookingId,
                                   @AuthenticationPrincipal Owner owner, Locale locale, RedirectAttributes flash) {
        tournamentAccessService.assertCanManageTournament(owner, tournamentId);
        return updatePairSettlement(tournamentId, locale, flash,
                () -> pairSettlements.recordNoShow(tournamentId, bookingId, owner.getId()));
    }

    @PostMapping("/{tournamentId}/payments/pair-replacement")
    public String recordPaidPairReplacement(@PathVariable Long tournamentId, @RequestParam UUID bookingId,
                                            @RequestParam UUID replacementId, @AuthenticationPrincipal Owner owner,
                                            Locale locale, RedirectAttributes flash) {
        tournamentAccessService.assertCanManageTournament(owner, tournamentId);
        return updatePairSettlement(tournamentId, locale, flash,
                () -> pairSettlements.recordPaidReplacement(tournamentId, bookingId, replacementId, owner.getId()));
    }

    private String updatePairSettlement(Long tournamentId, Locale locale, RedirectAttributes flash, Runnable action) {
        try {
            action.run();
            flash.addFlashAttribute("successMessage", messages.getMessage("admin.pair_settlement.saved", null, locale));
        } catch (IllegalStateException | ResponseStatusException error) {
            flash.addFlashAttribute("errorMessage", messages.getMessage("admin.pair_settlement.unavailable", null, locale));
        }
        return "redirect:/admin/tournaments/" + tournamentId + "/payments";
    }

    @PostMapping("/{tournamentId}/payments/add-team")
    public String saveAndAddTeam(@PathVariable Long tournamentId,
                                  @ModelAttribute PaymentUpdateForm form,
                                  @RequestParam Long registrationId,
                                  @AuthenticationPrincipal Owner owner,
                                  RedirectAttributes redirectAttributes) {
        log.info("Adding team from registration {} for tournament {}", registrationId, tournamentId);
        tournamentAccessService.assertCanManageTournament(owner, tournamentId);

        try {
            List<PaymentUpdateDto> updates = parsePaymentUpdates(form.getPayments());
            var review = attendance.saveAndInclude(tournamentId, updates, owner.getId(), registrationId);
            if (!review.isEmpty()) redirectAttributes.addFlashAttribute("attendanceReview", review);
            redirectAttributes.addFlashAttribute("successMessage", "Pagos guardados y equipo agregado al torneo");
        } catch (InvalidStateException error) {
            redirectAttributes.addFlashAttribute("errorMessage", messages.getMessage(error.getMessage(),
                    null, error.getMessage(), LocaleContextHolder.getLocale()));
        } catch (Exception e) {
            log.error("Error adding team from registration {} for tournament {}", registrationId, tournamentId, e);
            redirectAttributes.addFlashAttribute("errorMessage", "Error al agregar equipo: " + e.getMessage());
        }

        return "redirect:/admin/tournaments/" + tournamentId + "/payments";
    }

    /**
     * Для AMERICANO_TEAMS помечает, у каких пар уже можно (или уже нельзя, потому что готово)
     * показать кнопку "Добавить команду" на странице оплат — только главная строка парной
     * регистрации, ещё не добавленная как AmericanoTeam. Резервные (WAITLIST) пары исключены:
     * addTeamFromRegistration всё равно отклонит их (требует CONFIRMED/PARTNER_INVITED),
     * и кнопка не должна показываться для того, что заведомо закончится ошибкой.
     */
    private void markTeamPlayoffEligibility(Long tournamentId, List<PaymentManagementViewDto> players) {
        players.stream()
                .filter(p -> p.isMainRow() && !p.isPartnerRow() && p.isDoubleRegistration() && !p.isReserve() && !p.isSolo())
                .forEach(p -> {
                    boolean already = teamPlayoffService.isRegisteredAsTeam(tournamentId, p.getPlayerId());
                    p.setCanAddToTeamPlayoff(!already);
                    p.setAlreadyInTeamPlayoff(already);
                });
    }

    @PostMapping("/{tournamentId}/payments/save")
    public String savePayments(@PathVariable Long tournamentId,
                               @ModelAttribute PaymentUpdateForm form,
                               @AuthenticationPrincipal Owner owner,
                               RedirectAttributes redirectAttributes) {
        log.info("Saving payment data for tournament: {}", tournamentId);
        tournamentAccessService.assertCanManageTournament(owner, tournamentId);

        try {
            List<PaymentUpdateDto> updates = parsePaymentUpdates(form.getPayments());
            var review = attendance.save(tournamentId, updates, owner.getId());
            if (!review.isEmpty()) redirectAttributes.addFlashAttribute("attendanceReview", review);
            redirectAttributes.addFlashAttribute("successMessage", "Datos de pago guardados correctamente");
        } catch (InvalidStateException error) {
            redirectAttributes.addFlashAttribute("errorMessage", messages.getMessage(error.getMessage(),
                    null, error.getMessage(), LocaleContextHolder.getLocale()));
        } catch (Exception e) {
            log.error("Error saving payment data", e);
            redirectAttributes.addFlashAttribute("errorMessage", "Error al guardar: " + e.getMessage());
        }

        return "redirect:/admin/tournaments/" + tournamentId + "/payments";
    }

    @PostMapping("/{tournamentId}/payments/attendance")
    public String confirmAttendance(@PathVariable Long tournamentId, @ModelAttribute AttendanceForm form,
                                     @AuthenticationPrincipal Owner owner, Locale locale,
                                     RedirectAttributes flash) {
        tournamentAccessService.assertCanManageTournament(owner, tournamentId);
        try {
            attendance.markArrived(tournamentId, form.getChoices().stream().map(row ->
                    new PaymentAttendanceWorkflow.Arrival(row.getRegistrationId(), row.isPartnerRow(),
                            row.getBookingId(), row.isArrived())).toList());
            flash.addFlashAttribute("successMessage", messages.getMessage("admin.payments.presence.saved", null, locale));
        } catch (InvalidStateException error) {
            flash.addFlashAttribute("errorMessage", messages.getMessage("admin.payments.presence.stale", null, locale));
        }
        return "redirect:/admin/tournaments/" + tournamentId + "/payments";
    }

    // Маппинг формы (строки с "сырыми" строковыми значениями — безопасно биндятся
    // Spring MVC даже когда поле пустое) в типизированный PaymentUpdateDto.
    private List<PaymentUpdateDto> parsePaymentUpdates(List<PaymentRowForm> rows) {
        return IntStream.range(0, rows.size())
                .mapToObj(i -> toPaymentUpdateDto(rows.get(i), i))
                .toList();
    }

    private PaymentUpdateDto toPaymentUpdateDto(PaymentRowForm row, int index) {
        PaymentUpdateDto dto = new PaymentUpdateDto();
        dto.setRegistrationId(row.getRegistrationId());
        dto.setPaymentId(parseLongOrLog(row.getPaymentId(), index, "paymentId"));
        dto.setHasPayment(row.isHasPayment());
        dto.setOriginalAttended(row.getOriginalAttended());
        dto.setOriginalPairBookingId(row.getOriginalPairBookingId());
        dto.setPartnerRow(row.isPartnerRow());
        dto.setAttended(row.isAttended());
        dto.setParticipationConfirmed(row.isParticipationConfirmed());
        dto.setOriginalParticipationConfirmed(row.getOriginalParticipationConfirmed());
        dto.setAmount(parseAmountOrLog(row.getAmount(), index));
        dto.setCurrency(row.getCurrency());
        dto.setPaymentStatus(parseEnumOrNull(PaymentStatus.class, row.getPaymentStatus()));
        dto.setPaymentMethod(parseEnumOrNull(PaymentMethod.class, row.getPaymentMethod()));
        dto.setTransactionId(row.getTransactionId());
        dto.setNotes(row.getNotes());
        return dto;
    }

    private Long parseLongOrLog(String value, int index, String fieldName) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            log.warn("Invalid {} at index {}: {}", fieldName, index, value);
            return null;
        }
    }

    private BigDecimal parseAmountOrLog(String value, int index) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return new BigDecimal(value);
        } catch (NumberFormatException e) {
            log.warn("Invalid amount at index {}: {}", index, value);
            return null;
        }
    }

    private static <E extends Enum<E>> E parseEnumOrNull(Class<E> type, String value) {
        return (value == null || value.isBlank()) ? null : Enum.valueOf(type, value);
    }

    /**
     * Обёртка верхнего уровня для @ModelAttribute — Spring MVC биндит вложенный
     * список через индексированные имена полей формы (payments[i].xxx).
     */
    @Data
    public static class PaymentUpdateForm {
        private List<PaymentRowForm> payments = new ArrayList<>();
    }

    @Data
    public static class PaymentRowForm {
        private Long registrationId;
        private String paymentId;
        private boolean hasPayment;
        private boolean partnerRow;
        private boolean attended;
        private Boolean originalAttended;
        private UUID originalPairBookingId;
        private boolean participationConfirmed;
        private Boolean originalParticipationConfirmed;
        private String amount;
        private String currency;
        private String paymentStatus;
        private String paymentMethod;
        private String transactionId;
        private String notes;
    }

    @Data
    public static class AttendanceForm {
        private List<AttendanceRow> choices = new ArrayList<>();
    }

    @Data
    public static class AttendanceRow {
        private long registrationId;
        private boolean partnerRow;
        private UUID bookingId;
        private boolean arrived;
    }
}
