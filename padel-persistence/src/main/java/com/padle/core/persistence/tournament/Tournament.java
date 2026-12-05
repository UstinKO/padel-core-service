package com.padle.core.persistence.tournament;

import com.padle.core.application.tournament.AmericanoFinalOrder;
import com.padle.core.application.tournament.GenderFormat;
import com.padle.core.application.tournament.Modalidad;
import com.padle.core.application.tournament.Nivel;
import com.padle.core.application.tournament.TournamentAccessContext;
import com.padle.core.application.tournament.TournamentStatus;
import com.padle.core.application.tournament.TournamentType;
import com.padle.core.application.tournament.TournamentVisibility;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

import static com.padle.core.application.tournament.Nivel.*;

@Entity
@Table(name = "tournaments_db")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@ToString(exclude = {"infoDetallada", "registrations"})
public class Tournament {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "club_id", nullable = false)
    private Long clubId;

    @Column(name = "nombre", nullable = false, length = 255)
    private String nombre;

    @Column(name = "fecha_inicio", nullable = false)
    private LocalDate fechaInicio;

    @Column(name = "hora_inicio", nullable = false)
    private LocalTime horaInicio;

    @Column(name = "duracion", length = 50)
    private String duracion;

    @Column(name = "duration_minutes")
    private Integer durationMinutes;

    @Column(name = "time_zone", nullable = false, length = 100)
    @Builder.Default
    private String timeZone = "America/Argentina/Buenos_Aires";

    @Column(name = "genero_formato", nullable = false, length = 20)
    @Enumerated(EnumType.STRING)
    private GenderFormat generoFormato;

    @Enumerated(EnumType.STRING)
    @Column(name = "categoria_nivel")
    private Nivel categoriaNivel;

    @Column(name = "tipo", nullable = false, length = 20)
    @Enumerated(EnumType.STRING)
    private TournamentType tipo;

    @Enumerated(EnumType.STRING)
    @Column(name = "modalidad", nullable = false, length = 20)
    private Modalidad modalidad;

    @Column(name = "cupo_max", nullable = false)
    private Integer cupoMax;

    @Column(name = "precio", nullable = false, precision = 10, scale = 2)
    private BigDecimal precio;

    @Column(name = "moneda", nullable = false, length = 10)
    @Builder.Default
    private String moneda = "ARS";

    @Column(name = "estado", nullable = false, length = 30)
    @Enumerated(EnumType.STRING)
    @Builder.Default
    private TournamentStatus estado = TournamentStatus.REGISTRO_ABIERTO;

    @Enumerated(EnumType.STRING)
    @Column(name = "americano_final_order")
    private AmericanoFinalOrder americanoFinalOrder;

    @Column(name = "deadline_cancelacion")
    private LocalDateTime deadlineCancelacion;

    @Column(name = "info_detallada", columnDefinition = "TEXT")
    private String infoDetallada;

    @Column(name = "contacto_organizador", nullable = false, length = 100)
    private String contactoOrganizador;

    @Column(name = "organizer_name", length = 160)
    private String organizerName;

    @Column(name = "organizer_phone", length = 20)
    private String organizerPhone;

    @Column(name = "organizer_country", length = 2)
    private String organizerCountry;

    @Column(name = "organizer_contact_original", columnDefinition = "TEXT")
    private String organizerContactOriginal;

    // Текст реквизитов конкретного мероприятия, вводимый организатором.
    @Column(name = "payment_instructions", columnDefinition = "TEXT")
    private String paymentInstructions;

    // Новые условия парного Americano версионируются независимо от старых заявок.
    @Column(name = "pair_terms_version", nullable = false)
    @Builder.Default
    private Integer pairTermsVersion = 1;

    @Column(name = "faq_url", length = 500)
    private String faqUrl;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @Column(name = "created_by")
    private Long createdBy;

    @Column(name = "is_active", nullable = false)
    @Builder.Default
    private Boolean isActive = true;

    @Column(name = "is_test_tournament", nullable = false)
    @Builder.Default
    private Boolean testTournament = false;

    @Column(name = "owner_id")
    private Long ownerId;

    // Момент отправки email-напоминания за 5ч до старта парного турнира.
    // NULL — ещё не отправлено; не-NULL — отправлено (или обработано без CONFIRMED-игроков),
    // повторная отправка не выполняется даже после редактирования турнира.
    @Column(name = "pair_reminder_sent_at")
    private LocalDateTime pairReminderSentAt;

    // Момент отправки email-напоминания за 5ч до старта индивидуального турнира
    // (AMERICANO, KING_OF_COURT) либо Cancha Abierta. Общее поле для обоих писем —
    // на турнир приходится ровно один tipo, коллизий нет. Та же семантика, что у pairReminderSentAt.
    @Column(name = "start_reminder_sent_at")
    private LocalDateTime startReminderSentAt;

    // Показывать ли уровень игрока (PlayerPadel.nivelJugador) рядом с каждым участником
    // в публичном списке зарегистрированных — настройка конкретного турнира, по умолчанию
    // выключено.
    @Column(name = "mostrar_nivel", nullable = false)
    @Builder.Default
    private Boolean mostrarNivel = false;

    // Видимость турнира — PUBLICO (попадает в публичные списки/расписание) или
    // SOLO_POR_ENLACE (закрытое мероприятие: не в списках/навигации, доступно только по
    // прямой ссылке /torneo/{id}). Enum, а не boolean — задел под будущий третий режим
    // «по приглашению» без новой миграции.
    @Enumerated(EnumType.STRING)
    @Column(name = "visibilidad", nullable = false, length = 30)
    @Builder.Default
    private TournamentVisibility visibilidad = TournamentVisibility.PUBLICO;

    @Column(name = "team_waiting_start_at")
    private LocalDateTime teamWaitingStartAt;

    @Column(name = "team_waiting_finished_at")
    private LocalDateTime teamWaitingFinishedAt;

    // Связь с регистрациями
    @OneToMany(mappedBy = "tournament", cascade = CascadeType.ALL, fetch = FetchType.LAZY)
    @Builder.Default
    private List<TournamentRegistration> registrations = new ArrayList<>();

    // Вспомогательные методы
    public LocalDateTime getFechaHoraInicioCompleta() {
        return LocalDateTime.of(fechaInicio, horaInicio);
    }

    public LocalDateTime getTeamWaitingPlannedStart() {
        if (teamWaitingStartAt != null) return teamWaitingStartAt;
        if (fechaInicio == null || horaInicio == null) return null;
        return getFechaHoraInicioCompleta().atZone(java.time.ZoneId.of(timeZone))
                .withZoneSameInstant(java.time.ZoneId.systemDefault()).toLocalDateTime();
    }

    public boolean isRegistrationOpen() {
        return estado == TournamentStatus.REGISTRO_ABIERTO;
    }

    public LocalDateTime calculateDefaultDeadline() {
        LocalDateTime startDateTime = LocalDateTime.of(fechaInicio, horaInicio);
        return startDateTime.minusHours(24);
    }

    // Единый источник дедлайна отмены — индивидуальный, если задан организатором,
    // иначе дефолт "старт - 24ч". Используется и проверкой отмены, и всеми уведомлениями игроку,
    // чтобы текст сообщений не мог расходиться с тем, что реально проверяет canCancelRegistration().
    public LocalDateTime getEffectiveDeadlineCancelacion() {
        return deadlineCancelacion != null ? deadlineCancelacion : calculateDefaultDeadline();
    }

    private static final DateTimeFormatter CANCELLATION_DEADLINE_FORMAT = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    public TournamentAccessContext accessContext() {
        return new TournamentAccessContext(getId(), getOwnerId(), getClubId());
    }

    // Отформатированный эффективный дедлайн — для показа игроку в email/UI,
    // тот же формат, что использует страница турнира для поля "Fecha límite de cancelación".
    public String getFormattedCancellationDeadline() {
        return getEffectiveDeadlineCancelacion().format(CANCELLATION_DEADLINE_FORMAT);
    }

    public boolean canCancelRegistration() {
        return LocalDateTime.now().isBefore(getEffectiveDeadlineCancelacion());
    }

    public String getFormattedPrecio() {
        return moneda + " " + precio;
    }

    // Название турнира вручную не вводится — собирается из обязательных полей
    // generoFormato + categoriaNivel (например, "Masculino · C6").
    public static String generateNombre(GenderFormat generoFormato, Nivel categoriaNivel) {
        String genero = generoFormato != null ? generoFormato.getValue() : null;
        String nivel = categoriaNivel != null ? categoriaNivel.getDisplay() : null;

        if (genero == null && nivel == null) {
            return "Torneo";
        }
        if (genero == null) {
            return nivel;
        }
        if (nivel == null) {
            return genero;
        }
        return genero + " · " + nivel;
    }
}
