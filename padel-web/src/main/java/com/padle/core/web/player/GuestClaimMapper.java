package com.padle.core.web.player;

import com.padle.core.application.identity.GuestClaimModels;
import com.padle.core.padelcoreservice.dto.GuestProfileClaimDtos;
import org.mapstruct.Mapper;

import java.util.List;

@Mapper(componentModel = "spring")
public interface GuestClaimMapper {
    GuestClaimModels.Request request(GuestProfileClaimDtos.Request value);
    GuestClaimModels.ReviewDecision decision(GuestProfileClaimDtos.ReviewDecision value);
    GuestClaimModels.Approval approval(GuestProfileClaimDtos.Approval value);
    GuestClaimModels.ManualMerge merge(GuestProfileClaimDtos.ManualMerge value);
    GuestClaimModels.Activation activation(GuestProfileClaimDtos.Activation value);

    GuestProfileClaimDtos.RequestReceipt receipt(GuestClaimModels.RequestReceipt value);
    List<GuestProfileClaimDtos.RequestReceipt> receipts(List<GuestClaimModels.RequestReceipt> values);
    GuestProfileClaimDtos.Queue queue(GuestClaimModels.Queue value);
    GuestProfileClaimDtos.Review review(GuestClaimModels.Review value);
    GuestProfileClaimDtos.Result result(GuestClaimModels.Result value);
}
