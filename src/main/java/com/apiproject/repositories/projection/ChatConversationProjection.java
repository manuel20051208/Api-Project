package com.apiproject.repositories.projection;

import java.time.LocalDateTime;

/** Fila de la bandeja de chats: conversacion + las dos partes + ultimo mensaje + no leidos de quien consulta. */
public interface ChatConversationProjection {
    Long getId();
    Long getClientId();
    String getClientName();
    String getClientPhoto();
    Long getAdminId();
    String getBusinessName();
    String getAdminPhoto();
    Long getProductId();
    String getProductName();
    String getLastBody();
    String getLastSenderRole();
    LocalDateTime getLastCreatedAt();
    Long getUnreadCount();
    LocalDateTime getUpdatedAt();
}
