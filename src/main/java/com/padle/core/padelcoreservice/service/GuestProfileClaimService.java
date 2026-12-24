package com.padle.core.padelcoreservice.service;

import com.padle.core.web.admin.GuestProfileActions;

import com.padle.core.application.identity.GuestProfileClaims;
import com.padle.core.application.identity.GuestProfileClaims.Claim;
import com.padle.core.application.identity.GuestProfileClaims.ContactChoice;
import com.padle.core.application.identity.GuestProfileClaims.ProfileChoice;
import com.padle.core.application.identity.GuestProfileClaims.Status;
import com.padle.core.application.identity.GuestProfileClaims.Verification;
import com.padle.core.application.identity.GuestProfileHistory;
import com.padle.core.application.identity.PasswordResetTokens;
import com.padle.core.application.identity.PlayerContacts;
import com.padle.core.application.identity.PlayerIdentity;
import com.padle.core.application.identity.PlayerProfiles;
import com.padle.core.application.identity.PlayerProfiles.Profile;
import com.padle.core.application.identity.ProfileMergePlayers;
import com.padle.core.application.identity.ProfileMergePreparation;
import com.padle.core.padelcoreservice.config.GuestClaimContact;
import com.padle.core.padelcoreservice.dto.GuestProfileClaimDtos;
import com.padle.core.padelcoreservice.dto.GuestProfileClaimDtos.*;
import com.padle.core.padelcoreservice.exception.AccountException;
import io.micrometer.core.annotation.Timed;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class GuestProfileClaimService implements GuestProfileActions {
    private final PlayerProfiles players;
    private final PlayerContacts contacts;
    private final ProfileMergePlayers mergePlayers;
    private final GuestClaimContact claimContact;
    private final GuestProfileClaims claims;
    private final GuestProfileHistory history;
    private final PasswordResetTokens resetTokens;
    private final PasswordEncoder passwordEncoder;
    private final ProfileMergePreparation preparation;

    @Transactional
    public RequestReceipt request(Profile account, Request input) {
        if (account.isGuestAccount()) {
            throw new AccountException(HttpStatus.FORBIDDEN, "PLAYER_REQUIRED");
        }
        String phone = lockPhone(input.phone());
        var existing = claims.matchingRequest(account.id(), phone, false);
        var claim = existing.orElseGet(() -> claims.saveRequest(account.id(), phone));
        if (!claim.phone().equals(phone)) {
            throw conflict("GUEST_CLAIM_OPEN_FOR_OTHER_PHONE");
        }
        return receipt(claim, account);
    }

    public List<RequestReceipt> ownRequests(Profile account) {
        return claims.forAccount(account.id()).stream().map(claim -> receipt(claim, account)).toList();
    }

    private RequestReceipt receipt(Claim claim, Profile account) {
        return new RequestReceipt(claim.reference(), claim.number(), claimContact.url().orElse(null),
                account.getNombreCompleto(), claim.status(), claim.createdAt());
    }

    public Queue queue(String search, Status status, int page) {
        String query = search.strip();
        int pageSize = 30;
        // SQL принимает NULL, если поисковый запрос не распознан как телефон.
        var rows = claims.queue(query, contacts.claimPhoneKey(query).orElse(null), status, pageSize + 1,
                (long) page * pageSize);
        return new Queue(claims.pendingCount(), rows.stream().limit(pageSize).toList(), rows.size() > pageSize);
    }

    public Review review(UUID reference) {
        var request = claims.request(reference, false).orElseThrow(GuestProfileClaimService::missing);
        var account = players.findById(request.accountId()).orElseThrow(GuestProfileClaimService::missing);
        if (request.status() == Status.MERGED || request.status() == Status.REJECTED) {
            return Optional.ofNullable(request.guestId()).flatMap(players::findById)
                    .map(guest -> comparison(request.number(), request.status(), request.phone(), account, guest,
                            List.of(), request.reviewReason()))
                    .orElseGet(() -> comparison(request.number(), request.status(), request.phone(), account, null,
                            List.of(), request.reviewReason()));
        }
        var candidates = candidates(request.phone(), account.id());
        var guest = candidates.size() == 1 && candidates.get(0).isGuestAccount() ? candidates.get(0) : null;
        var blockers = guest == null ? List.of(candidateFailure(candidates)) : blockers(guest, account, request.phone());
        return comparison(request.number(), request.status(), request.phone(), account, guest, blockers, request.reviewReason());
    }

    public List<ProfileChoice> profileChoices(String search, boolean guest) {
        return claims.profileChoices(search.strip(), guest);
    }

    @Timed("player.profile.merge.search")
    public List<ProfileChoice> sourceChoices(String search) {
        return claims.sourceChoices(search.strip());
    }

    @Timed("player.profile.merge.review")
    public Review manualReview(long guestId, long accountId) {
        var guest = players.findById(guestId).orElseThrow(GuestProfileClaimService::missing);
        var account = players.findById(accountId).orElseThrow(GuestProfileClaimService::missing);
        var previous = claims.resolved(guestId);
        if (previous.filter(id -> id == accountId && guestId != accountId).isPresent()) {
            return comparison(0, Status.MERGED, null, account, guest, List.of(), null);
        }
        var phone = contacts.claimPhoneKey(guest.telefono());
        var profileConflicts = manualProfileBlockers(guest, account);
        var plan = preparation.inspect(guestId, accountId);
        // В ответе сохраняется прежний nullable submittedPhone.
        var result = comparison(0, Status.PENDING, phone.orElse(null), account, guest,
                java.util.stream.Stream.concat(profileConflicts.stream(), plan.conflicts().stream()).distinct().toList(), null);
        return new Review(result.accountId(), result.accountEmail(), result.approved(), result.number(), result.status(),
                result.submittedPhone(), result.account(), result.guest(), result.conflicts(),
                java.util.stream.Stream.concat(result.differences().stream(), plan.differences().stream()).toList(),
                result.reviewReason(), result.readiness(), plan.revision());
    }

    private Review comparison(long number, Status status, String phone, Profile account, Profile guest,
                              List<String> blockers, String reviewReason) {
        var differences = new ArrayList<String>();
        if (guest != null) {
            var phoneKey = Optional.ofNullable(guest.telefono()).filter(this::hasText).flatMap(contacts::claimPhoneKey);
            if (!hasText(guest.telefono())) differences.add("GUEST_PHONE_MISSING");
            else if (phoneKey.isEmpty()) differences.add("GUEST_PHONE_INVALID");
            else if (candidates(phoneKey.orElseThrow(), account.id()).size() > 1) {
                differences.add("GUEST_PHONE_AMBIGUOUS");
            }
            if (differentPhone(guest, account)) differences.add("PHONE_DIFFERS");
            if (sideConflict(guest, account)) differences.add("PLAYING_SIDE_DIFFERS");
            if (guest.nivelJugador() != null && account.nivelJugador() != guest.nivelJugador()) {
                differences.add("LEVEL_DIFFERS");
            }
            if (hasText(guest.telegramUsername())
                    && !Objects.equals(guest.telegramUsername(), account.telegramUsername())) {
                differences.add("TELEGRAM_DIFFERS");
            }
        }
        return new Review(account.id(), account.email(), status == Status.MERGED, number, status, phone,
                profile(account), guest == null ? null : profile(guest), blockers, List.copyOf(differences), reviewReason,
                readiness(status, guest, blockers, differences), null);
    }

    private Readiness readiness(Status status, Profile guest, List<String> blockers, List<String> differences) {
        if (status == Status.MERGED) return Readiness.COMPLETED;
        if (status == Status.REJECTED || guest == null || !blockers.isEmpty()) return Readiness.FORBIDDEN;
        return differences.stream().anyMatch(List.of("PHONE_DIFFERS", "GUEST_PHONE_INVALID", "GUEST_PHONE_MISSING",
                "PLAYING_SIDE_DIFFERS", "GUEST_PHONE_AMBIGUOUS")::contains) ? Readiness.NEEDS_RESOLUTION : Readiness.AVAILABLE;
    }

    private GuestProfileClaimDtos.Profile profile(Profile player) {
        var counts = history.counts(player.id());
        return new GuestProfileClaimDtos.Profile(player.id(), player.getNombreCompleto(), player.email(), player.telefono(),
                player.telegramUsername(), player.nivelJugador() == null ? null : player.nivelJugador().name(),
                counts.registrations(), counts.results(), player.playingSide(), player.isGuestAccount(), player.activo());
    }

    @Transactional
    public Review decide(UUID reference, ReviewDecision input, long ownerId) {
        var claim = claims.request(reference, true).orElseThrow(GuestProfileClaimService::missing);
        if (claim.status() == Status.MERGED || claim.status() == Status.REJECTED) {
            if (claim.status().name().equals(input.decision().name())) return review(reference);
            throw conflict("GUEST_CLAIM_ALREADY_DECIDED");
        }
        claims.decide(reference, Status.valueOf(input.decision().name()), ownerId, null);
        return review(reference);
    }

    @Transactional(noRollbackFor = NeedsDetails.class)
    public Result approve(UUID reference, Approval input, long ownerId) {
        // Старая форма уже требует вручную ввести фактический номер отправителя.
        // Новая форма также передаёт явную отметку и способ проверки.
        boolean legacyForm = input.verified() == null && input.verificationMethod() == null
                && input.guestId() == null && !input.replacePhone() && hasText(input.whatsappSenderPhone());
        if (!legacyForm) requireVerified(input.verified());
        var method = input.verificationMethod() == null ? Verification.WHATSAPP : input.verificationMethod();
        // Сначала блокируем телефон: ручное подтверждение и подтверждение заявки используют тот же порядок.
        var snapshot = claims.request(reference, false).orElseThrow(GuestProfileClaimService::missing);
        String phone = lockPhone(snapshot.phone());
        var request = claims.request(reference, true).orElseThrow(GuestProfileClaimService::missing);
        if (request.status() == Status.MERGED) return new Result(request.resolvedPlayerId());
        if (request.status() == Status.REJECTED) throw conflict("GUEST_CLAIM_ALREADY_DECIDED");
        requireSender(reference, method, input.whatsappSenderPhone(), phone, ownerId);
        var matches = candidates(phone, request.accountId());
        if (matches.size() != 1 || !matches.get(0).isGuestAccount()) {
            throw needDetails(reference, ownerId, candidateFailure(matches));
        }
        long guestId = matches.get(0).id();
        if (input.guestId() != null && input.guestId() != guestId) {
            throw needDetails(reference, ownerId, "GUEST_CLAIM_CONTACT_CONFLICT");
        }
        var profiles = lockPair(guestId, request.accountId());
        var blockers = blockers(profiles.guest(), profiles.account(), phone);
        if (!blockers.isEmpty()) throw needDetails(reference, ownerId, blockers.get(0));
        if (differentPhone(profiles.guest(), profiles.account()) && !input.replacePhone()) {
            throw needDetails(reference, ownerId, "GUEST_CLAIM_ACCOUNT_PHONE_DIFFERS");
        }
        merge(profiles, input.sideChoice());
        claims.approve(reference, guestId, request.accountId(), ownerId, method, false);
        return new Result(request.accountId());
    }

    @Transactional
    public Result manualMerge(ManualMerge input, long ownerId) {
        requireVerified(input.verified());
        if (input.guestId() == input.accountId()) throw conflict("GUEST_CLAIM_SAME_PROFILE");
        var guest = players.findById(input.guestId()).orElseThrow(GuestProfileClaimService::missing);
        var previous = claims.resolved(input.guestId()).filter(id -> id != input.guestId());
        if (previous.isPresent()) return alreadyMerged(previous.orElseThrow(), input.accountId());
        var phone = contacts.claimPhoneKey(guest.telefono());
        phone.ifPresent(key -> contacts.acquireContactLock(PlayerPhoneGuard.LOCK_PREFIX + key));
        var openClaim = phone.flatMap(key -> claims.matchingRequest(input.accountId(), key, true))
                .filter(claim -> claim.status() == Status.PENDING || claim.status() == Status.NEEDS_DETAILS);
        preparation.lockHistory();
        var pair = lockPair(input.guestId(), input.accountId());
        previous = claims.resolved(input.guestId()).filter(id -> id != input.guestId());
        if (previous.isPresent()) return alreadyMerged(previous.orElseThrow(), input.accountId());
        if (!phone.equals(contacts.claimPhoneKey(pair.guest().telefono()))) {
            throw conflict("GUEST_CLAIM_REVIEW_CHANGED");
        }
        var plan = reviewedPlan(input, pair);
        ContactChoice choice = input.contactChoice() == ContactChoice.KEEP_ACCOUNT ? ContactChoice.KEEP_ACCOUNT
                : manualContact(input, pair, phone.orElseThrow(() -> conflict("GUEST_CLAIM_CONTACT_CHOICE_REQUIRED")));
        if (input.verificationMethod() == Verification.WHATSAPP) {
            requireSender(null, input.verificationMethod(), input.whatsappSenderPhone(),
                    phone.orElseThrow(() -> conflict("GUEST_CLAIM_PHONE_VERIFICATION_UNAVAILABLE")), ownerId);
        }
        String keptPhone = choice == ContactChoice.KEEP_ACCOUNT ? pair.account().telefono() : pair.guest().telefono();
        preparation.beforeTransfer(input.guestId(), input.accountId());
        var side = input.sideChoice() == null && !pair.guest().isGuestAccount() ? SideChoice.ACCOUNT : input.sideChoice();
        merge(pair, side, keptPhone);
        if (openClaim.isPresent()) {
            claims.approve(openClaim.orElseThrow().reference(), input.guestId(), input.accountId(), ownerId,
                    input.verificationMethod(), true);
        } else {
            // Ручное объединение по очной проверке допускает отсутствие телефона в журнале.
            claims.recordManual(input.guestId(), input.accountId(), input.accountId(), phone.orElse(null), ownerId,
                    input.verificationMethod());
        }
        claims.contactResolution(input.guestId(), choice);
        preparation.finish(input.guestId(), input.accountId(), plan, side == null ? "ACCOUNT" : side.name());
        return new Result(input.accountId());
    }

    private ProfileMergePreparation.Plan reviewedPlan(ManualMerge input, ProfilePair pair) {
        var blockers = manualProfileBlockers(pair.guest(), pair.account());
        var plan = preparation.inspect(input.guestId(), input.accountId());
        if (!Objects.equals(input.revision(), plan.revision())) {
            throw conflict("GUEST_CLAIM_REVIEW_CHANGED");
        }
        if (!plan.conflicts().isEmpty()) throw conflict(plan.conflicts().get(0).split(":",2)[0]);
        if (!blockers.isEmpty()) throw conflict(blockers.get(0));
        return plan;
    }

    private Result alreadyMerged(long resolvedId, long accountId) {
        if (resolvedId != accountId) throw conflict("GUEST_CLAIM_ALREADY_MERGED");
        return new Result(accountId);
    }

    private ContactChoice manualContact(ManualMerge input, ProfilePair pair, String phone) {
        var matches = candidates(phone, pair.account().id());
        if (!matches.stream().map(Profile::id).toList().equals(List.of(pair.guest().id()))) {
            throw conflict("GUEST_CLAIM_PHONE_AMBIGUOUS");
        }
        if (differentPhone(pair.guest(), pair.account()) && !input.replacePhone()) {
            throw conflict("GUEST_CLAIM_ACCOUNT_PHONE_DIFFERS");
        }
        return ContactChoice.USE_GUEST_PHONE;
    }

    private void requireVerified(Boolean verified) {
        if (!Boolean.TRUE.equals(verified)) throw conflict("GUEST_CLAIM_VERIFICATION_REQUIRED");
    }

    private void requireSender(UUID reference, Verification method, String sender, String phone, long ownerId) {
        if (method == Verification.WHATSAPP && contacts.claimPhoneKey(sender).filter(phone::equals).isEmpty()) {
            if (reference == null) throw conflict("GUEST_CLAIM_PHONE_MISMATCH");
            throw needDetails(reference, ownerId, "GUEST_CLAIM_PHONE_MISMATCH");
        }
    }

    private NeedsDetails needDetails(UUID reference, long ownerId, String reason) {
        claims.decide(reference, Status.NEEDS_DETAILS, ownerId, reason);
        return new NeedsDetails(reason);
    }

    private List<String> manualProfileBlockers(Profile source, Profile account) {
        if (Objects.equals(source.id(), account.id())) return List.of("GUEST_CLAIM_SAME_PROFILE");
        if (!source.activo()) return List.of("GUEST_CLAIM_GUEST_INACTIVE");
        if (account.isGuestAccount()) return List.of("GUEST_CLAIM_ACCOUNT_IS_GUEST");
        if (!account.activo()) return List.of("GUEST_CLAIM_ACCOUNT_INACTIVE");
        return List.of();
    }

    private List<String> profileBlockers(Profile guest, Profile account) {
        if (Objects.equals(guest.id(), account.id())) return List.of("GUEST_CLAIM_SAME_PROFILE");
        if (!guest.isGuestAccount()) return List.of("GUEST_CLAIM_NOT_GUEST");
        if (!guest.activo()) return List.of("GUEST_CLAIM_GUEST_INACTIVE");
        if (account.isGuestAccount()) return List.of("GUEST_CLAIM_ACCOUNT_IS_GUEST");
        if (!account.activo()) return List.of("GUEST_CLAIM_ACCOUNT_INACTIVE");
        return history.conflicts(guest.id(), account.id());
    }

    private List<String> blockers(Profile guest, Profile account, String phone) {
        var profiles = profileBlockers(guest, account);
        if (!profiles.isEmpty()) return profiles;
        if (phone == null || contacts.claimPhoneKey(guest.telefono()).filter(phone::equals).isEmpty()) {
            return List.of("GUEST_CLAIM_PHONE_INVALID");
        }
        var matches = candidates(phone, account.id());
        if (!matches.stream().map(Profile::id).toList().equals(List.of(guest.id()))) {
            return List.of(candidateFailure(matches));
        }
        return List.of();
    }

    private String candidateFailure(List<Profile> matches) {
        if (matches.isEmpty()) return "GUEST_CLAIM_GUEST_NOT_FOUND";
        if (matches.size() > 1) return "GUEST_CLAIM_PHONE_AMBIGUOUS";
        return "GUEST_CLAIM_NOT_GUEST";
    }

    private List<Profile> candidates(String phone, Long accountId) {
        return contacts.findActiveProfilesByClaimPhoneKey(phone).stream()
                .filter(player -> !Objects.equals(player.id(), accountId)).toList();
    }

    private ProfilePair lockPair(long guestId, long accountId) {
        var locked = mergePlayers.lockProfiles(List.of(guestId, accountId));
        return new ProfilePair(locked.stream().filter(p -> p.id() == guestId).findFirst()
                        .orElseThrow(GuestProfileClaimService::missing),
                locked.stream().filter(p -> p.id() == accountId).findFirst()
                        .orElseThrow(GuestProfileClaimService::missing));
    }

    private void merge(ProfilePair pair, SideChoice sideChoice) {
        merge(pair, sideChoice, pair.guest().telefono());
    }

    private void merge(ProfilePair pair, SideChoice sideChoice, String phone) {
        var guest = pair.guest();
        var account = pair.account();
        if (sideConflict(guest, account) && sideChoice == null) throw conflict("GUEST_CLAIM_PLAYING_SIDE_CONFLICT");
        var side = account.playingSide() == null || (sideConflict(guest, account) && sideChoice == SideChoice.GUEST)
                ? guest.playingSide() : account.playingSide();
        var telegram = Optional.ofNullable(guest.telegramUsername())
                .filter(value -> value.matches("@?[A-Za-z0-9_]{5,32}"))
                .filter(value -> !hasText(account.telegramUsername())).orElse(account.telegramUsername());
        history.transfer(guest.id(), account.id(), account.email());
        resetTokens.revokeForPlayer(guest.id());
        mergePlayers.retire(guest.id(), randomPasswordHash(), LocalDateTime.now());
        mergePlayers.updateMergedProfile(account.id(), phone, telegram, side);
    }

    private boolean sideConflict(Profile guest, Profile account) {
        return guest.playingSide() != null && account.playingSide() != null
                && guest.playingSide() != account.playingSide();
    }

    private boolean differentPhone(Profile guest, Profile account) {
        return hasText(account.telefono()) && !contacts.claimPhoneKey(guest.telefono())
                .equals(contacts.claimPhoneKey(account.telefono()));
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private record ProfilePair(Profile guest, Profile account) {}

    // Только проверенные отказы до переноса фиксируют статус уточнения.
    private static final class NeedsDetails extends AccountException {
        private NeedsDetails(String code) {
            super(HttpStatus.CONFLICT, code);
        }
    }

    @Transactional
    public Result activate(long guestId, Activation input, long ownerId) {
        String phone = lockPhone(input.whatsappSenderPhone());
        var profile = mergePlayers.lockProfiles(List.of(guestId)).stream().findFirst()
                .orElseThrow(GuestProfileClaimService::missing);
        String email = input.email().strip().toLowerCase(Locale.ROOT);
        if (claims.resolved(guestId).filter(id -> id == guestId).isPresent()
                && profile.email().equalsIgnoreCase(email) && contacts.claimPhoneKey(profile.telefono()).filter(phone::equals).isPresent()) {
            return new Result(guestId);
        }
        if (!Objects.equals(findGuest(phone, null).id(), guestId)) {
            throw conflict("GUEST_CLAIM_PHONE_MISMATCH");
        }
        contacts.acquireContactLock("player-email:" + email);
        if (PlayerIdentity.isGuestEmail(email) || players.existsByEmailIgnoreCase(email)) {
            throw conflict("GUEST_CLAIM_EMAIL_IN_USE");
        }
        resetTokens.revokeForPlayer(profile.id());
        mergePlayers.activate(profile.id(), email, randomPasswordHash(), LocalDateTime.now());
        claims.recordManual(guestId, null, guestId, phone, ownerId, Verification.WHATSAPP);
        history.updatePartnerEmail(guestId, email);
        return new Result(guestId);
    }

    private Profile findGuest(String phone, Long allowedAccountId) {
        var matches = contacts.findActiveProfilesByClaimPhoneKey(phone).stream()
                .filter(player -> !Objects.equals(player.id(), allowedAccountId)).toList();
        if (matches.size() != 1 || !matches.get(0).isGuestAccount()) {
            throw conflict(candidateFailure(matches));
        }
        return matches.get(0);
    }

    private String lockPhone(String input) {
        String key = phoneKey(input);
        contacts.acquireContactLock(PlayerPhoneGuard.LOCK_PREFIX + key);
        return key;
    }

    private String phoneKey(String input) {
        return contacts.claimPhoneKey(input).orElseThrow(() -> conflict("GUEST_CLAIM_PHONE_INVALID"));
    }

    private String randomPasswordHash() {
        return passwordEncoder.encode(UUID.randomUUID().toString());
    }

    private static AccountException missing() {
        return new AccountException(HttpStatus.NOT_FOUND, "GUEST_CLAIM_NOT_FOUND");
    }

    private static AccountException conflict(String code) {
        return new AccountException(HttpStatus.CONFLICT, code);
    }
}
