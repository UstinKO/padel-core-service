package com.padle.core.padelcoreservice.dto;

import com.padle.core.application.identity.GuestProfileClaims.QueueItem;
import com.padle.core.application.identity.GuestProfileClaims.ContactChoice;
import com.padle.core.application.identity.GuestProfileClaims.Verification;
import com.padle.core.application.identity.GuestProfileClaims.Status;
import com.padle.core.application.identity.PlayingSide;

import com.padle.core.padelcoreservice.validation.NotDisposableEmail;
import com.padle.core.padelcoreservice.validation.ValidDomain;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public final class GuestProfileClaimDtos {
    private GuestProfileClaimDtos() {}

    public record Request(@NotBlank @Size(max = 32) String phone) {}

    public enum Decision { NEEDS_DETAILS, REJECTED }
    public enum SideChoice { ACCOUNT, GUEST }
    public enum Readiness { AVAILABLE, NEEDS_RESOLUTION, FORBIDDEN, COMPLETED }

    public record Approval(@Size(max = 32) String whatsappSenderPhone, Boolean verified,
                           Verification verificationMethod, @Positive Long guestId, boolean replacePhone, SideChoice sideChoice) {
        public Approval(String phone, Boolean verified, Verification method, Long guestId, boolean replacePhone) {
            this(phone, verified, method, guestId, replacePhone, null);
        }
    }

    public record ManualMerge(@Positive long guestId, @Positive long accountId, @NotNull Boolean verified,
                              @NotNull Verification verificationMethod, @Size(max = 32) String whatsappSenderPhone,
                              boolean replacePhone, SideChoice sideChoice, ContactChoice contactChoice, @Size(max = 64) String revision) {
        public ManualMerge(long guestId, long accountId, Boolean verified, Verification method, String phone, boolean replacePhone) {
            this(guestId, accountId, verified, method, phone, replacePhone, null, null, null);
        }
        public ManualMerge(long guestId, long accountId, Boolean verified, Verification method, String phone,
                           boolean replacePhone, SideChoice sideChoice) {
            this(guestId, accountId, verified, method, phone, replacePhone, sideChoice, null, null);
        }
        public ManualMerge(long guestId, long accountId, Boolean verified, Verification method, String phone,
                           boolean replacePhone, SideChoice sideChoice, ContactChoice contactChoice) {
            this(guestId, accountId, verified, method, phone, replacePhone, sideChoice, contactChoice, null);
        }
    }

    public record ReviewDecision(@NotNull Decision decision) {}

    public record Activation(
            @NotBlank @Size(max = 32) String whatsappSenderPhone,
            @NotBlank @Size(max = 150) @Email @ValidDomain @NotDisposableEmail String email) {}

    public record RequestReceipt(UUID reference, long number, String whatsappUrl, String playerName,
                                 Status status, OffsetDateTime createdAt) {}

    public record Queue(long pendingCount, List<QueueItem> items, boolean hasMore) {}

    public record Profile(long id, String name, String email, String phone, String telegram, String level,
                          long registrations, long results, PlayingSide playingSide, boolean guest, boolean active) {}

    public record Review(long accountId, String accountEmail, boolean approved, long number, Status status,
                         String submittedPhone, Profile account, Profile guest, List<String> conflicts,
                         List<String> differences, String reviewReason, Readiness readiness, String revision) {}

    public record Result(long playerId) {}
}
