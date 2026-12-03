package com.apiproject.services.search;

import com.apiproject.repositories.search.ProductSearchRepository.Key;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RankFusionTest {

    private static final Key A = new Key("NEW", 1L);
    private static final Key B = new Key("NEW", 2L);
    private static final Key C = new Key("SECOND_HAND", 1L); // mismo id que A, otro tipo: no se mezclan

    @Test
    void elQueSaleEnLasDosListasGana_yScoreNormalizado() {
        List<RankFusion.Fused> out = RankFusion.fuse(List.of(A, B), List.of(B, C), 10);

        assertEquals(B, out.getFirst().key());
        assertEquals(RankFusion.BOTH, out.getFirst().matchedBy());
        assertEquals(3, out.size());
        assertTrue(out.getFirst().score() <= 1.0 && out.getFirst().score() > out.get(1).score());
        assertEquals(RankFusion.SEMANTIC, out.stream().filter(f -> f.key().equals(A)).findFirst().orElseThrow().matchedBy());
        assertEquals(RankFusion.TEXT, out.stream().filter(f -> f.key().equals(C)).findFirst().orElseThrow().matchedBy());
    }

    @Test
    void primeroEnAmbas_esScore1_ySoloTexto_tambienNormaliza() {
        assertEquals(1.0, RankFusion.fuse(List.of(A), List.of(A), 5).getFirst().score());
        assertEquals(1.0, RankFusion.fuse(List.of(), List.of(B, A), 5).getFirst().score());
        assertEquals(RankFusion.TEXT, RankFusion.fuse(List.of(), List.of(B), 5).getFirst().matchedBy());
    }

    @Test
    void respetaLimit_yListasVacias() {
        assertEquals(1, RankFusion.fuse(List.of(A, B), List.of(C), 1).size());
        assertTrue(RankFusion.fuse(List.of(), List.of(), 5).isEmpty());
    }

    @Test
    void repetidoEnLaMismaLista_cuentaUnaVez() {
        List<RankFusion.Fused> out = RankFusion.fuse(List.of(A, A, B), List.of(), 5);
        assertEquals(2, out.size());
        assertEquals(A, out.getFirst().key());
    }
}
