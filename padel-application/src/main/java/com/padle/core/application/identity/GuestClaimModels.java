package com.padle.core.application.identity;

import com.padle.core.application.identity.GuestProfileClaims.QueueItem;
import com.padle.core.application.identity.GuestProfileClaims.ContactChoice;
import com.padle.core.application.identity.GuestProfileClaims.Verification;
import com.padle.core.application.identity.GuestProfileClaims.Status;
import com.padle.core.application.identity.PlayingSide;


import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public final class GuestClaimModels {
    private GuestClaimModels() {}

    public record Request(String phone) {}

    public enum Decision { NEEDS_DETAILS, REJECTED }
    public enum SideChoice { ACCOUNT, GUEST }
    public enum Readiness { AVAILABLE, NEEDS_RESOLUTION, FORBIDDEN, COMPLETED }

    public record Approval(String whatsappSenderPhone, Boolean verified,
                           Verification verificationMethod, Long guestId, boolean replacePhone, SideChoice sideChoice) {}

    public record ManualMerge(long guestId, long accountId, Boolean verified,
                              Verification verificationMethod, String whatsappSenderPhone,
                              boolean replacePhone, SideChoice sideChoice, ContactChoice contactChoice, String revision) {}

    public record ReviewDecision(Decision decision) {}

    public record Activation(
            String whatsappSenderPhone,
            String email) {}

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
