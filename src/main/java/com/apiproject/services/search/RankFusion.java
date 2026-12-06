package com.apiproject.services.search;

import com.apiproject.repositories.search.ProductSearchRepository.Key;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Reciprocal Rank Fusion: junta los rankings semantico y de texto sin tener que comparar sus
 * puntajes (coseno vs trigram no estan en la misma escala). Cada lista aporta 1 / (K + posicion);
 * un producto que sale arriba en las dos gana. K = 60 es el valor del paper original (Cormack et al.,
 * 2009) y el que usan Elasticsearch/OpenSearch por defecto.
 * <p>
 * El score final se normaliza a 0..1 dividiendo por el maximo posible (primero en las dos listas),
 * para que el front y la busqueda cercana lo puedan usar como "relevancia".
 */
public final class RankFusion {

    public static final int K = 60;

    public static final String SEMANTIC = "SEMANTIC";
    public static final String TEXT = "TEXT";
    public static final String BOTH = "BOTH";

    // Conservamos el producto, su puntaje combinado y las ramas que lo encontraron.
    public record Fused(Key key, double score, String matchedBy) {
    }

    private RankFusion() {
    }

    /**
     * @param semantic ranking semantico (mejor primero); vacio si no hay busqueda semantica
     * @param text     ranking de texto (mejor primero)
     */
    public static List<Fused> fuse(List<Key> semantic, List<Key> text, int limit) {
        int lists = (semantic.isEmpty() ? 0 : 1) + (text.isEmpty() ? 0 : 1);
        if (lists == 0) {
            return List.of();
        }
        double max = lists * (1.0 / (K + 1));
        Map<Key, double[]> acc = new LinkedHashMap<>(); // [score, enSemantico, enTexto]
        add(acc, semantic, 1);
        add(acc, text, 2);

        List<Fused> out = new ArrayList<>(acc.size());
        acc.forEach((key, v) -> out.add(new Fused(key, round4(v[0] / max),
                v[1] > 0 && v[2] > 0 ? BOTH : v[1] > 0 ? SEMANTIC : TEXT)));
        out.sort(Comparator.comparingDouble(Fused::score).reversed());
        return out.size() > limit ? List.copyOf(out.subList(0, limit)) : out;
    }

    private static void add(Map<Key, double[]> acc, List<Key> ranking, int flag) {
        for (int i = 0; i < ranking.size(); i++) {
            double[] v = acc.computeIfAbsent(ranking.get(i), k -> new double[3]);
            if (v[flag] > 0) {
                continue; // repetido en la misma lista: cuenta la mejor posicion
            }
            v[0] += 1.0 / (K + i + 1);
            v[flag] = 1;
        }
    }

    private static double round4(double d) {
        return Math.round(d * 10_000) / 10_000.0;
    }
}
