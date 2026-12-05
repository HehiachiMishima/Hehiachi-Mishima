package oracle.admin.service;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import oracle.common.exception.PeticionInvalidaException;
import oracle.common.exception.RecursoNoEncontradoException;

/** Validaciones comunes de los lotes de los tableros de accesos (antes de abrir la transaccion). */
final class Lotes {

    private Lotes() {
    }

    /** Sin repetidos y en el orden pedido. */
    static Set<Long> unicos(List<Long> ids) {
        return new LinkedHashSet<>(ids);
    }

    static void exigirCambios(int total) {
        if (total == 0) {
            throw new PeticionInvalidaException("No hay cambios que guardar.");
        }
    }

    /** Un mismo id no puede ir en dos listas del lote (p. ej. agregar y quitar). */
    static void exigirDisjuntos(Set<Long> a, String nombreA, Set<Long> b, String nombreB) {
        for (Long id : a) {
            if (b.contains(id)) {
                throw new PeticionInvalidaException(
                        "El id " + id + " está a la vez en '" + nombreA + "' y en '" + nombreB + "'.");
            }
        }
    }

    static Set<Long> union(Collection<Long> a, Collection<Long> b) {
        Set<Long> todos = new LinkedHashSet<>(a);
        todos.addAll(b);
        return todos;
    }

    /** Indexa lo encontrado por id; si falta alguno de los pedidos, 404 con el primero. */
    static <T> Map<Long, T> exigirExistentes(Collection<Long> pedidos, List<T> encontrados,
                                             Function<T, Long> id, String entidad) {
        Map<Long, T> porId = new LinkedHashMap<>();
        for (T fila : encontrados) {
            porId.put(id.apply(fila), fila);
        }
        for (Long pedido : pedidos) {
            if (!porId.containsKey(pedido)) {
                throw new RecursoNoEncontradoException("No existe el " + entidad + " con id " + pedido + ".");
            }
        }
        return porId;
    }

    /** «2 agregados y 1 quitado», «1 concedido»… */
    static String resumen(String... partes) {
        StringBuilder s = new StringBuilder();
        for (String p : partes) {
            if (p == null) {
                continue;
            }
            if (!s.isEmpty()) {
                s.append(", ");
            }
            s.append(p);
        }
        return s.toString();
    }

    static String cuenta(int n, String singular, String plural) {
        return n == 0 ? null : n + " " + (n == 1 ? singular : plural);
    }
}
