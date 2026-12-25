package com.padle.core.padelcoreservice.dto;

import com.padle.core.application.identity.PlayingSide;

import com.padle.core.application.registration.PaymentMethod;
import com.padle.core.application.registration.PaymentStatus;
import lombok.Data;

import java.math.BigDecimal;
import java.util.UUID;

@Data
public class PaymentManagementViewDto implements com.padle.core.application.registration.PaymentAttendance.Participant {

    // Данные регистрации
    private Long registrationId;
    private UUID pairBookingId;
    private Long playerId;
    private String playerName;
    private String playerEmail;
    private String playerPhone;
    private String telegramUsername;
    private Integer position;
    /** Только для резерва ({@link #isReserve}) — позиция в очереди WAITLIST. */
    private Integer waitlistPosition;
    private Boolean attended;
    private Boolean participationConfirmed;

    // ── Поля для партнёра незарегистрированного на сайте ──
    private boolean isPartnerRow;           // ← ДОБАВЛЕНО: true = виртуальная строка партнёра
    private Long mainRegistrationId;        // ← ДОБАВЛЕНО: id основной регистрации пары
    private String partnerPhone;            // ← ДОБАВЛЕНО: телефон партнёра
    private String partnerEmail;            // ← ДОБАВЛЕНО: email партнёра

    // Данные платежа
    private Long paymentId;
    private BigDecimal amount;
    private String currency;
    private PaymentStatus paymentStatus;
    private PaymentMethod paymentMethod;
    private String transactionId;
    private String notes;

    // Флаг для нового платежа (если еще нет платежа)
    private boolean hasPayment;

    // Служебное поле для группировки пар при нормализации позиций (не выводится в шаблоне)
    private Long pairGroupId;

    /** Строка главного игрока пары (не партнёра в БД) — определяет, куда класть кнопку "Добавить команду". */
    private boolean isMainRow;

    /** Парная регистрация (в отличие от одиночной "ищу пару") — только парные можно добавить как AmericanoTeam. */
    private boolean isDoubleRegistration;

    // ── Добавление пары в Team Playoff прямо со страницы оплат ──
    // Заполняются контроллером поверх generic-данных PaymentService только для AMERICANO_TEAMS.
    private boolean canAddToTeamPlayoff;
    private boolean alreadyInTeamPlayoff;
    private String pairPresence;

    /** true — регистрация в резерве (WAITLIST), а не в основном составе. */
    private boolean isReserve;

    private boolean solo;
    private String registrationStatus;
    private String playerLevel;

    private PlayingSide playerPlayingSide;
}
