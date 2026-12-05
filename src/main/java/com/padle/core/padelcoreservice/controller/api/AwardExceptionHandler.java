package com.padle.core.padelcoreservice.controller.api;

import com.padle.core.application.community.AwardException;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import org.springframework.context.MessageSource;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestControllerAdvice(assignableTypes={AwardController.class,AwardAdminController.class})
@RequiredArgsConstructor
public class AwardExceptionHandler {
    private final MessageSource messages;
    @ExceptionHandler(AwardException.class)
    public ProblemDetail handle(AwardException error,Locale locale) {
        var status = error.code()==AwardException.Code.VERSION_CONFLICT?HttpStatus.CONFLICT:HttpStatus.UNPROCESSABLE_ENTITY;
        var result=ProblemDetail.forStatusAndDetail(status,messages.getMessage("awards.error."+error.code().name(),null,locale));
        result.setProperty("code","AWARDS_"+error.code().name());return result;
    }
}
