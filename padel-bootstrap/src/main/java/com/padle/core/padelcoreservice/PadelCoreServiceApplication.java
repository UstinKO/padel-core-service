package com.padle.core.padelcoreservice;

import com.padle.core.persistence.PersistenceConfiguration;
import com.padle.core.web.WebConfiguration;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Import;

@SpringBootApplication
@Import({PersistenceConfiguration.class, WebConfiguration.class})
public class PadelCoreServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(PadelCoreServiceApplication.class, args);
    }

}
