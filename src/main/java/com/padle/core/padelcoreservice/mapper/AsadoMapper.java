package com.padle.core.padelcoreservice.mapper;

import com.padle.core.application.community.AsadoModels;
import com.padle.core.padelcoreservice.dto.AsadoDtos;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring")
public interface AsadoMapper {
    @Mapping(target = "telegramUrl", expression = "java(signup.telegramUrl())")
    @Mapping(target = "total", expression = "java(signup.total())")
    @Mapping(target = "outstanding", expression = "java(signup.outstanding())")
    @Mapping(target = "overpaid", expression = "java(signup.overpaid())")
    @Mapping(target = "smallPortions", expression = "java(signup.smallPortions())")
    @Mapping(target = "meatGrams", expression = "java(signup.meatGrams())")
    AsadoDtos.Signup signup(AsadoModels.Signup signup);
}
