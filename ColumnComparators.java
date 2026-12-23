package hsupertable.sorting;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.text.Collator;
import java.util.Comparator;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Comparateur par défaut du tri de HTable. Accepte n'importe quel contenu de
 * colonne, y compris des types mélangés, et définit toujours un ordre total
 * cohérent (condition exigée par le tri de Java).
 * Ordre : nombres, puis valeurs Comparable non textuelles (dates, booléens,
 * enums...), puis textes (et objets non Comparable, triés sur leur texte).
 */
public final class ColumnComparators {

    private static final int RANK_NUMBER = 0;
    private static final int RANK_COMPARABLE = 1;
    private static final int RANK_TEXT = 2;

    public static final Comparator<Object> DEFAULT = new DefaultComparator();

    private ColumnComparators() {
    }

    private static final class DefaultComparator implements Comparator<Object> {

        private final Collator collator = Collator.getInstance();

        @Override
        public int compare(Object a, Object b) {
            if (a == null || b == null) {
                return a == b ? 0 : (a == null ? -1 : 1);
            }
            int rankA = rank(a);
            int rankB = rank(b);
            if (rankA != rankB) {
                return Integer.compare(rankA, rankB);
            }
            switch (rankA) {
                case RANK_NUMBER:
                    return compareNumbers((Number) a, (Number) b);
                case RANK_COMPARABLE:
                    return compareComparables(a, b);
                default:
                    return collator.compare(a.toString(), b.toString());
            }
        }
    }

    private static int rank(Object value) {
        if (value instanceof Number) {
            return RANK_NUMBER;
        }
        if (value instanceof CharSequence) {
            return RANK_TEXT;
        }
        return value instanceof Comparable ? RANK_COMPARABLE : RANK_TEXT;
    }

    @SuppressWarnings("unchecked")
    private static int compareComparables(Object a, Object b) {
        if (a.getClass() == b.getClass()) {
            return ((Comparable<Object>) a).compareTo(b);
        }
        return a.getClass().getName().compareTo(b.getClass().getName());
    }

    private static int compareNumbers(Number a, Number b) {
        if (isIntegral(a) && isIntegral(b)) {
            return Long.compare(a.longValue(), b.longValue());
        }
        double da = a.doubleValue();
        double db = b.doubleValue();
        if (Double.isNaN(da) || Double.isInfinite(da)
                || Double.isNaN(db) || Double.isInfinite(db)) {
            return Double.compare(da, db);
        }
        return toBigDecimal(a).compareTo(toBigDecimal(b));
    }

    private static boolean isIntegral(Number n) {
        return n instanceof Integer || n instanceof Long || n instanceof Short
                || n instanceof Byte || n instanceof AtomicInteger
                || n instanceof AtomicLong;
    }

    private static BigDecimal toBigDecimal(Number n) {
        if (n instanceof BigDecimal) {
            return (BigDecimal) n;
        }
        if (n instanceof BigInteger) {
            return new BigDecimal((BigInteger) n);
        }
        if (isIntegral(n)) {
            return BigDecimal.valueOf(n.longValue());
        }
        return new BigDecimal(n.doubleValue());
    }
}