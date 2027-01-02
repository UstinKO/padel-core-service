package com.padle.core.web.admin;

import com.padle.core.application.identity.GuestProfileClaims.ProfileChoice;
import com.padle.core.application.identity.GuestProfileClaims.Status;
import com.padle.core.application.identity.PlayerProfiles.Profile;
import com.padle.core.padelcoreservice.dto.GuestProfileClaimDtos.*;
import java.util.List;
import java.util.UUID;

public interface GuestProfileActions {
    Result activate(long guestId, Activation input, long ownerId);

    Result approve(UUID reference, Approval input, long ownerId);

    Review decide(UUID reference, ReviewDecision input, long ownerId);

    Result manualMerge(ManualMerge input, long ownerId);

    Review manualReview(long guestId, long accountId);

    List<RequestReceipt> ownRequests(Profile account);

    List<ProfileChoice> profileChoices(String search, boolean guest);

    Queue queue(String search, Status status, int page);

    RequestReceipt request(Profile account, Request input);

    Review review(UUID reference);

    List<ProfileChoice> sourceChoices(String search);
}
