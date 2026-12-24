package com.padle.core.padelcoreservice.service;

import com.padle.core.application.identity.GuestClaimWorkflow;
import com.padle.core.application.identity.GuestProfileClaims.ProfileChoice;
import com.padle.core.application.identity.GuestProfileClaims.Status;
import com.padle.core.application.identity.PlayerProfiles.Profile;
import com.padle.core.padelcoreservice.dto.GuestProfileClaimDtos.*;
import com.padle.core.padelcoreservice.exception.AccountException;
import com.padle.core.web.admin.GuestProfileActions;
import com.padle.core.web.player.GuestClaimMapper;
import io.micrometer.core.annotation.Timed;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

@Service
@RequiredArgsConstructor
public class GuestProfileClaimService implements GuestProfileActions {
    private final GuestClaimWorkflow claims;
    private final GuestClaimMapper mapper;

    public RequestReceipt request(Profile player, Request input) {
        return mapper.receipt(inWeb(() -> claims.request(player, mapper.request(input))));
    }

    public List<RequestReceipt> ownRequests(Profile player) {
        return mapper.receipts(inWeb(() -> claims.ownRequests(player)));
    }

    public Queue queue(String search, Status status, int page) {
        return mapper.queue(inWeb(() -> claims.queue(search, status, page)));
    }

    public Review review(UUID reference) {
        return mapper.review(inWeb(() -> claims.review(reference)));
    }

    public List<ProfileChoice> profileChoices(String search, boolean guest) {
        return inWeb(() -> claims.profileChoices(search, guest));
    }

    @Timed("player.profile.merge.search")
    public List<ProfileChoice> sourceChoices(String search) {
        return inWeb(() -> claims.sourceChoices(search));
    }

    @Timed("player.profile.merge.review")
    public Review manualReview(long guestId, long accountId) {
        return mapper.review(inWeb(() -> claims.manualReview(guestId, accountId)));
    }

    public Review decide(UUID reference, ReviewDecision input, long ownerId) {
        return mapper.review(inWeb(() -> claims.decide(reference, mapper.decision(input), ownerId)));
    }

    public Result approve(UUID reference, Approval input, long ownerId) {
        return mapper.result(inWeb(() -> claims.approve(reference, mapper.approval(input), ownerId)));
    }

    public Result manualMerge(ManualMerge input, long ownerId) {
        return mapper.result(inWeb(() -> claims.manualMerge(mapper.merge(input), ownerId)));
    }

    public Result activate(long guestId, Activation input, long ownerId) {
        return mapper.result(inWeb(() -> claims.activate(guestId, mapper.activation(input), ownerId)));
    }

    private static <T> T inWeb(Supplier<T> command) {
        try {
            return command.get();
        } catch (GuestClaimWorkflow.Rejected failure) {
            var status = switch (failure.reason()) {
                case FORBIDDEN -> HttpStatus.FORBIDDEN;
                case NOT_FOUND -> HttpStatus.NOT_FOUND;
                case CONFLICT -> HttpStatus.CONFLICT;
            };
            throw new AccountException(status, failure.getMessage());
        }
    }
}
