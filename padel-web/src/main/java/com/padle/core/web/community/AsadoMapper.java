package com.padle.core.web.community;

import com.padle.core.application.community.AsadoModels;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

@Mapper(componentModel = "spring")
public interface AsadoMapper {
    @Mapping(target = "telegramUrl", expression = "java(signup.telegramUrl())")
    @Mapping(target = "total", expression = "java(signup.total())")
    @Mapping(target = "outstanding", expression = "java(signup.outstanding())")
    @Mapping(target = "overpaid", expression = "java(signup.overpaid())")
    AsadoDtos.Signup signup(AsadoModels.Signup signup);
}
