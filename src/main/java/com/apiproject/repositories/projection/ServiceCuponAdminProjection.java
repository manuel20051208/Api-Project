package com.apiproject.repositories.projection;

import java.time.LocalDateTime;

public interface ServiceCuponAdminProjection extends CuponAdminProjection {
    LocalDateTime getStartDate();
    boolean getAppliesToAll();
}
