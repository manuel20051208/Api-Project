package com.apiproject.services.general.routing;

import org.springframework.web.server.ResponseStatusException;

import java.util.Locale;

import static org.springframework.http.HttpStatus.BAD_REQUEST;

/** Como viaja el cliente hasta la tienda. Cada modo usa su propio servidor OSRM (perfil). */
public enum TravelMode {
    DRIVING, WALKING, CYCLING;

    /** null o vacio = DRIVING. Acepta driving|walking|cycling (sin importar mayusculas). */
    public static TravelMode parse(String value) {
        if (value == null || value.isBlank()) {
            return DRIVING;
        }
        try {
            return valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(BAD_REQUEST, "mode debe ser driving, walking o cycling");
        }
    }

    /** Nombre en minusculas, como lo recibe y lo devuelve la API. */
    public String apiName() {
        return name().toLowerCase(Locale.ROOT);
    }
}
