package com.apiproject.repositories.projection;

import java.time.LocalDateTime;

public interface SecondHandCuponAdminProjection extends CuponAdminProjection {
    LocalDateTime getStartDate();
    boolean getAppliesToAll();
}
