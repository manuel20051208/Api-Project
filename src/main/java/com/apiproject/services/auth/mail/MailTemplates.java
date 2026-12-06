package com.apiproject.services.auth.mail;

import org.springframework.web.util.HtmlUtils;

import java.util.List;

/**
 * Plantilla HTML de marca para todos los correos (cuenta y avisos). HTML con tablas y estilos
 * en linea: es lo unico que respetan Gmail/Outlook. Siempre va acompanado de una version en
 * texto plano (multipart/alternative) para clientes que no muestran HTML.
 * Todo texto dinamico se escapa (nombres, productos, codigos).
 */
public final class MailTemplates {

    private MailTemplates() {
    }

    /**
     * Contenido de un correo: titulo, parrafos, filas opcionales (etiqueta/valor), boton y nota final.
     * code (opcional): codigo de un solo uso que se muestra grande, para escribirlo a mano. Los
     * datos secretos van ahi y NUNCA en buttonUrl: el click-tracking del proveedor reescribe los enlaces.
     */
    public record Content(
            String preheader,
            String title,
            String greetingName,
            List<String> paragraphs,
            List<Row> rows,
            String buttonLabel,
            String buttonUrl,
            String footnote,
            String code
    ) {
        public Content(String preheader, String title, String greetingName, List<String> paragraphs,
                       List<Row> rows, String buttonLabel, String buttonUrl, String footnote) {
            this(preheader, title, greetingName, paragraphs, rows, buttonLabel, buttonUrl, footnote, null);
        }

        @Override
        public String toString() {
            return "Content[title=" + title + "]"; // sin el codigo
        }
    }

    // Guardamos una pareja de etiqueta y valor para mostrar detalles en el correo.
    public record Row(String label, String value) {
    }

    // Guardamos el nombre, color y enlace que comparten los correos de la marca.
    public record Brand(String name, String color, String siteUrl) {
    }

    public static String html(Brand brand, Content c) {
        String color = safeColor(brand.color());
        StringBuilder body = new StringBuilder();
        body.append("<p style=\"margin:0 0 16px;font-size:16px;color:#111827;\">")
                .append(esc(greeting(c.greetingName()))).append("</p>");
        for (String p : c.paragraphs()) {
            body.append("<p style=\"margin:0 0 16px;font-size:15px;line-height:1.6;color:#374151;\">")
                    .append(esc(p)).append("</p>");
        }
        if (c.code() != null) {
            body.append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" style=\"margin:8px 0 24px;\"><tr>")
                    .append("<td align=\"center\" style=\"padding:18px 12px;background:#f3f4f6;border-radius:10px;")
                    .append("font-family:'SFMono-Regular',Consolas,'Courier New',monospace;font-size:34px;font-weight:700;")
                    .append("letter-spacing:10px;color:").append(color).append(";\">")
                    .append(esc(c.code())).append("</td></tr></table>");
        }
        if (c.rows() != null && !c.rows().isEmpty()) {
            body.append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" ")
                    .append("style=\"margin:8px 0 20px;border:1px solid #e5e7eb;border-radius:8px;border-collapse:separate;\">");
            for (Row r : c.rows()) {
                body.append("<tr><td style=\"padding:10px 14px;font-size:14px;color:#6b7280;border-bottom:1px solid #f3f4f6;\">")
                        .append(esc(r.label()))
                        .append("</td><td align=\"right\" style=\"padding:10px 14px;font-size:14px;font-weight:600;color:#111827;border-bottom:1px solid #f3f4f6;\">")
                        .append(esc(r.value())).append("</td></tr>");
            }
            body.append("</table>");
        }
        if (c.buttonUrl() != null) {
            String url = esc(c.buttonUrl());
            body.append("<table role=\"presentation\" cellpadding=\"0\" cellspacing=\"0\" style=\"margin:8px 0 24px;\"><tr>")
                    .append("<td style=\"border-radius:8px;background:").append(color).append(";\">")
                    .append("<a href=\"").append(url).append("\" target=\"_blank\" ")
                    .append("style=\"display:inline-block;padding:14px 28px;font-size:15px;font-weight:600;color:#ffffff;text-decoration:none;border-radius:8px;\">")
                    .append(esc(c.buttonLabel())).append("</a></td></tr></table>")
                    .append("<p style=\"margin:0 0 16px;font-size:12px;line-height:1.5;color:#9ca3af;\">")
                    .append("Si el boton no funciona, copia este enlace en tu navegador:<br>")
                    .append("<a href=\"").append(url).append("\" style=\"color:#6b7280;word-break:break-all;\">")
                    .append(url).append("</a></p>");
        }
        if (c.footnote() != null) {
            body.append("<p style=\"margin:16px 0 0;font-size:13px;line-height:1.5;color:#6b7280;\">")
                    .append(esc(c.footnote())).append("</p>");
        }

        String brandName = esc(brand.name());
        String site = brand.siteUrl() == null ? "" : esc(brand.siteUrl());
        return "<!DOCTYPE html><html lang=\"es\"><head><meta charset=\"UTF-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>" + esc(c.title()) + "</title></head>"
                + "<body style=\"margin:0;padding:0;background:#f3f4f6;font-family:-apple-system,'Segoe UI',Roboto,Helvetica,Arial,sans-serif;\">"
                // preheader: el resumen que muestra la bandeja, oculto en el cuerpo
                + "<div style=\"display:none;max-height:0;overflow:hidden;opacity:0;\">" + esc(c.preheader()) + "</div>"
                + "<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" style=\"background:#f3f4f6;padding:32px 12px;\"><tr><td align=\"center\">"
                + "<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" style=\"max-width:560px;background:#ffffff;border-radius:12px;overflow:hidden;\">"
                + "<tr><td style=\"background:" + color + ";padding:20px 32px;font-size:20px;font-weight:700;color:#ffffff;letter-spacing:.3px;\">" + brandName + "</td></tr>"
                + "<tr><td style=\"padding:32px;\">"
                + "<h1 style=\"margin:0 0 20px;font-size:22px;line-height:1.3;color:#111827;\">" + esc(c.title()) + "</h1>"
                + body
                + "</td></tr>"
                + "<tr><td style=\"padding:20px 32px;background:#f9fafb;border-top:1px solid #e5e7eb;font-size:12px;line-height:1.5;color:#9ca3af;\">"
                + "Este correo lo envio " + brandName + " automaticamente; no respondas a esta direccion."
                + (site.isEmpty() ? "" : "<br><a href=\"" + site + "\" style=\"color:#6b7280;\">" + site + "</a>")
                + "</td></tr></table></td></tr></table></body></html>";
    }

    public static String text(Brand brand, Content c) {
        StringBuilder sb = new StringBuilder();
        sb.append(greeting(c.greetingName())).append("\n\n");
        for (String p : c.paragraphs()) {
            sb.append(p).append("\n\n");
        }
        if (c.code() != null) {
            sb.append("Tu codigo: ").append(c.code()).append("\n\n");
        }
        if (c.rows() != null) {
            for (Row r : c.rows()) {
                sb.append("- ").append(r.label()).append(": ").append(r.value()).append('\n');
            }
            if (!c.rows().isEmpty()) {
                sb.append('\n');
            }
        }
        if (c.buttonUrl() != null) {
            sb.append(c.buttonLabel()).append(":\n").append(c.buttonUrl()).append("\n\n");
        }
        if (c.footnote() != null) {
            sb.append(c.footnote()).append("\n\n");
        }
        sb.append("-- \n").append(brand.name());
        if (brand.siteUrl() != null) {
            sb.append(" · ").append(brand.siteUrl());
        }
        return sb.append('\n').toString();
    }

    private static String greeting(String name) {
        return name == null || name.isBlank() ? "Hola," : "Hola " + name.trim() + ",";
    }

    private static String esc(String s) {
        return s == null ? "" : HtmlUtils.htmlEscape(s);
    }

    /** Solo #rgb/#rrggbb: el color va dentro de un atributo style. */
    private static String safeColor(String color) {
        return color != null && color.matches("#[0-9a-fA-F]{3}([0-9a-fA-F]{3})?") ? color : "#111827";
    }
}
