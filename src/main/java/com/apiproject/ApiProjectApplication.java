package com.apiproject;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Arranca la API. Las anotaciones prenden cache (Caffeine), tareas programadas y async,
 * para que correos y embeddings corran fuera del hilo de la peticion.
 */
@SpringBootApplication
@EnableCaching
@EnableScheduling
@EnableAsync // correo de restablecimiento fuera del hilo de la peticion
public class ApiProjectApplication {
    public static void main(String[] args) {
        SpringApplication.run(ApiProjectApplication.class, args);
    }
}