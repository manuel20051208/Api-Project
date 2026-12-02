package com.apiproject.controllers.support;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.web.server.ResponseStatusException;

import static org.springframework.http.HttpStatus.BAD_REQUEST;

/**
 * Paginacion opcional para listados que el front hoy lee como array:
 * <ul>
 *   <li>Sin {@code page} ni {@code size}: la lista completa de siempre (array JSON).</li>
 *   <li>Con alguno de los dos: un {@code Page} ({@code content}, {@code totalElements},
 *       {@code totalPages}, {@code number}, {@code size}...). page base 0 (default 0),
 *       size 1..max (default 20); fuera de rango = 400.</li>
 * </ul>
 * Asi el front migra pantalla por pantalla sin romper las que siguen esperando un array.
 */
public final class Paging {

    public static final int DEFAULT_SIZE = 20;
    public static final int MAX_SIZE = 100;

    private Paging() {
    }

    public static Pageable of(Integer page, Integer size) {
        if (page == null && size == null) {
            return Pageable.unpaged();
        }
        int p = page == null ? 0 : page;
        int s = size == null ? DEFAULT_SIZE : size;
        if (p < 0) {
            throw new ResponseStatusException(BAD_REQUEST, "page debe ser mayor o igual a 0");
        }
        if (s < 1 || s > MAX_SIZE) {
            throw new ResponseStatusException(BAD_REQUEST, "size debe estar entre 1 y " + MAX_SIZE);
        }
        return PageRequest.of(p, s);
    }

    /** Array si no se pidio pagina; Page si se pidio. */
    public static Object body(Page<?> result, Pageable requested) {
        return requested.isPaged() ? result : result.getContent();
    }
}
