package com.apiproject.repositories.projection;

/** Recibimos el promedio y total de reseñas sin cargar la entidad completa. */
public interface ProductReviewSummaryProjection {
    Double getAverageStars();
    Long getTotalReviews();
}
