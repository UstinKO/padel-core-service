package com.padle.core.padelcoreservice.service.conduct;

import com.padle.core.application.conduct.history.ConductAction;
import com.padle.core.application.conduct.history.ConductSubject;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface ConductChange {
    ConductAction value();
    ConductSubject subject() default ConductSubject.TOURNAMENT;
    int argument() default 0;
}
