package com.apiproject.repositories.reportGenerator;

import com.apiproject.enums.FileTypes;
import com.apiproject.repositories.projection.ReportDashboardProjection;

import java.io.IOException;
import java.util.List;

/** Definimos qué entrega cada exportador al generar un reporte. */
public interface ReportService {
    byte[] export(List<ReportDashboardProjection> data) throws IOException;
    String getContentType();
    FileTypes getType();
    String getFileExtension();
    String getFileName();
}