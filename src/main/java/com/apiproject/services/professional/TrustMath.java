package com.apiproject.services.professional;

/**
 * Formulas de confianza compartidas por la ficha del profesional y la busqueda (deben dar lo mismo).
 */
public final class TrustMath {

    /** Calificacion previa supuesta y su peso (en "resenas"): evita que 1 resena de 5 gane a 40 de 4.8. */
    public static final double PRIOR_RATING = 4.0;
    public static final double PRIOR_WEIGHT = 5.0;

    private TrustMath() {
    }

    /** Promedio bayesiano: (PRIOR_WEIGHT * PRIOR_RATING + suma) / (PRIOR_WEIGHT + n). Sin resenas = PRIOR_RATING. */
    public static double bayesianRating(Double average, long count) {
        if (average == null || count <= 0) {
            return PRIOR_RATING;
        }
        return (PRIOR_WEIGHT * PRIOR_RATING + average * count) / (PRIOR_WEIGHT + count);
    }

    /** Factor 0.75..1.0 para mezclar la confianza en el orden de la busqueda (no domina a la relevancia). */
    public static double rankingFactor(Double average, long count) {
        return 0.75 + 0.25 * (bayesianRating(average, count) / 5.0);
    }
}
