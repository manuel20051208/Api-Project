package com.apiproject.services.general.routing;

/** OSRM no respondio, tardo demasiado o devolvio un error inesperado. Nunca se cachea. */
public class RoutingUnavailableException extends RuntimeException {

    public RoutingUnavailableException(String message) {
        super(message);
    }

    public RoutingUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
