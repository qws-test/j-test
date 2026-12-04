package ru.xlsxcompare.compare;

import ru.xlsxcompare.model.Diff;
import ru.xlsxcompare.model.Table;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Сравнение двух таблиц одинаковой структуры.
 *
 * Алгоритм:
 *  1. Проверка структуры (число колонок, заголовки).
 *  2. Построение ключа строки из выбранных «ключевых» колонок
 *     (по умолчанию — первая колонка; если не заданы — все колонки).
 *  3. Multiset-сопоставление строк по ключу:
 *       - пары «левая ↔ правая» с одним ключом сравниваются по позициям;
 *       - лишние левые строки → ROW_REMOVED, лишние правые → ROW_ADDED;
 *  4. Одиночные unmatched-строки дополнительно сопоставляются fuzzy-эвристикой
 *     (максимум похожести колонок), чтобы показать «изменённую строку»,
 *     а не пару «удалена + добавлена».
 *  5. Изменённые ячейки группируются в один Diff по непрерывным колонкам.
 */
public final class DiffEngine {

    /** Минимальная доля совпавших колонок для fuzzy-сопоставления удалённой и добавленной строк. */
    private static final double FUZZY_THRESHOLD = 0.6;

    private DiffEngine() {
    }

    public record Result(List<Diff> diffs, List<String> notes) {

        public long count(Diff.Kind kind) {
            return diffs.stream().filter(d -> d.kind() == kind).count();
        }
    }

    public static Result compare(Table left, Table right, boolean[] keyCols) {
        List<Diff> diffs = new ArrayList<>();
        List<String> notes = new ArrayList<>();

        // --- 1. Структура -------------------------------------------------
        int cols = Math.min(left.columnCount(), right.columnCount());
        if (left.columnCount() != right.columnCount()) {
            diffs.add(new Diff(Diff.Kind.STRUCTURE, -1, 0, 0,
                    "Разное число столбцов: «" + left.fileName() + "» — "
                            + left.columnCount() + ", «" + right.fileName() + "» — "
                            + right.columnCount(), ""));
            notes.add("Столбцы выравниваются по номеру; сравнение только по первым "
                    + cols + " общим столбцам.");
        }
        for (int c = 0; c < cols; c++) {
            String hl = left.headers().get(c);
            String hr = right.headers().get(c);
            if (!hl.equals(hr)) {
                diffs.add(new Diff(Diff.Kind.STRUCTURE, -1, c, c,
                        "Столбец " + (c + 1) + ": заголовок «" + hl + "» ≠ «" + hr + "»", ""));
            }
        }

        // --- 2-3. Сопоставление по ключу ----------------------------------
        Map<String, Deque<Integer>> leftByKey = new LinkedHashMap<>();
        for (int i = 0; i < left.rowCount(); i++) {
            leftByKey.computeIfAbsent(left.key(i, keyCols), k -> new ArrayDeque<>()).add(i);
        }
        Map<String, Deque<Integer>> rightByKey = new HashMap<>();
        for (int j = 0; j < right.rowCount(); j++) {
            rightByKey.computeIfAbsent(right.key(j, keyCols), k -> new ArrayDeque<>()).add(j);
        }

        List<int[]> pairs = new ArrayList<>();          // [i, j] — совпали по ключу
        List<Integer> leftOnly = new ArrayList<>();     // левые строки без пары
        List<Integer> rightOnly = new ArrayList<>();    // правые строки без пары

        for (Map.Entry<String, Deque<Integer>> e : leftByKey.entrySet()) {
            Deque<Integer> lq = e.getValue();
            Deque<Integer> rq = rightByKey.get(e.getKey());
            while (!lq.isEmpty()) {
                int i = lq.poll();
                Integer j = (rq == null || rq.isEmpty()) ? null : rq.poll();
                if (j == null) {
                    leftOnly.add(i);
                } else {
                    pairs.add(new int[]{i, j});
                }
            }
        }
        for (Deque<Integer> rq : rightByKey.values()) {
            rightOnly.addAll(rq); // всё, что не было израсходовано на пары
        }
        rightOnly.sort(Integer::compareTo);

        // --- 4. Fuzzy-сопоставление одиночных unmatched --------------------
        Set<Integer> usedRight = new HashSet<>();
        for (int li : List.copyOf(leftOnly)) {
            int best = -1;
            double bestScore = 0;
            for (int rj = 0; rj < rightOnly.size(); rj++) {
                if (usedRight.contains(rj)) {
                    continue;
                }
                double score = similarity(left, right, li, rightOnly.get(rj), cols);
                if (score > bestScore) {
                    bestScore = score;
                    best = rj;
                }
            }
            if (best >= 0 && bestScore >= FUZZY_THRESHOLD) {
                pairs.add(new int[]{li, rightOnly.get(best)});
                usedRight.add(best);
                leftOnly.remove(Integer.valueOf(li));
            }
        }
        for (int rj : usedRight) {
            rightOnly.remove(Integer.valueOf(rj));
        }

        // --- 5. Сравнение спаренных строк ---------------------------------
        for (int[] p : pairs) {
            compareRow(left, right, p[0], p[1], cols, diffs);
        }
        for (int i : leftOnly) {
            diffs.add(new Diff(Diff.Kind.ROW_REMOVED, i + 1, 0, Math.max(0, cols - 1),
                rowPreview(left, i, cols), ""));
        }
        for (int j : rightOnly) {
            diffs.add(new Diff(Diff.Kind.ROW_ADDED, j + 1, 0, Math.max(0, cols - 1),
                    "", rowPreview(right, j, cols)));
        }

        diffs.sort((a, b) -> {
            int byKind = Integer.compare(a.kind().ordinal(), b.kind().ordinal());
            return byKind != 0 ? byKind : Integer.compare(a.row(), b.row());
        });
        return new Result(diffs, notes);
    }

    private static void compareRow(Table left, Table right, int i, int j, int cols, List<Diff> out) {
        String[] lr = left.row(i);
        String[] rr = right.row(j);
        int c = 0;
        while (c < cols) {
            if (!lr[c].equals(rr[c])) {
                int start = c;
                while (c < cols && !lr[c].equals(rr[c])) {
                    c++;
                }
                out.add(new Diff(Diff.Kind.CELL_CHANGED, i + 1, start, c - 1,
                        values(lr, start, c - 1), values(rr, start, c - 1)));
            } else {
                c++;
            }
        }
    }

    private static String values(String[] r, int from, int to) {
        StringBuilder sb = new StringBuilder();
        for (int c = from; c <= to; c++) {
            if (!sb.isEmpty()) {
                sb.append(" | ");
            }
            sb.append(Table.display(r[c]));
        }
        return sb.toString();
    }

    private static String rowPreview(Table t, int i, int cols) {
        return values(t.row(i), 0, cols - 1);
    }

    /** Доля совпавших колонок между двумя строками. */
    private static double similarity(Table left, Table right, int i, int j, int cols) {
        if (cols == 0) {
            return 0;
        }
        String[] lr = left.row(i);
        String[] rr = right.row(j);
        int same = 0;
        for (int c = 0; c < cols; c++) {
            if (lr[c].equals(rr[c])) {
                same++;
            }
        }
        return (double) same / cols;
    }
}
