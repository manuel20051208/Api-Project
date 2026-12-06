package com.apiproject.services.search;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Puente pequeño para la rama de texto: palabras habituales del cliente apuntan a categorias del
 * catalogo. No se usa en embeddings, porque el modelo ya relaciona esos conceptos.
 */
public final class QueryExpansion {
    private static final Map<String, List<String>> GROUPS = Map.of(
            "calzado", List.of("zapatos", "zapato", "tenis", "zapatillas", "botas", "calzado"),
            "ropa", List.of("camisa", "camisas", "pantalon", "pantalones", "ropa", "vestuario"),
            "celulares", List.of("celular", "celulares", "telefono", "telefonos", "movil", "tecnologia"),
            "climatizacion", List.of("aire", "acondicionado", "electrodomesticos", "climatizacion"));

    private QueryExpansion() {}

    /** Categorias equivalentes, sin repetir, para comparar con igualdad sin distinguir acentos. */
    public static List<String> categories(String query) {
        String normalized = normalize(query);
        List<String> result = new ArrayList<>();
        for (var entry : GROUPS.entrySet()) {
            if (entry.getValue().stream().anyMatch(word -> normalized.matches(".*\\b" + word + "\\b.*"))) {
                result.add(entry.getKey());
                if (entry.getKey().equals("ropa")) result.add("vestuario");
                if (entry.getKey().equals("celulares")) result.add("tecnologia");
                if (entry.getKey().equals("climatizacion")) result.add("electrodomesticos");
            }
        }
        return result;
    }

    // Normalizamos el texto para comparar sinonimos sin depender de mayusculas o tildes.
    public static String normalize(String value) {
        return Normalizer.normalize(value.toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "");
    }
}
