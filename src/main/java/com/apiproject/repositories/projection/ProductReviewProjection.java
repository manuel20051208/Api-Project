package com.apiproject.repositories.projection;

import java.time.LocalDateTime;

/** Recibimos la reseña con nombres de producto y cliente sin cargar la entidad completa. */
public interface ProductReviewProjection {
    Long getId();
    Long getProductId();
    String getProductName();
    Long getClientId();
    String getClientName();
    Integer getStars();
    String getReviews();
    LocalDateTime getCreatedAt();
    LocalDateTime getUpdatedAt();
}
