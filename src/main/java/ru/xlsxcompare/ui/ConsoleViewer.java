package ru.xlsxcompare.ui;

import ru.xlsxcompare.model.Diff;
import ru.xlsxcompare.model.Table;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Интерактивный консольный просмотр различий:
 * список diff'ов с подсветкой, переходы n/p/g/G, фильтр по типу.
 */
public final class ConsoleViewer {

    // ANSI
    private static final String RESET = "\033[0m";
    private static final String BOLD = "\033[1m";
    private static final String DIM = "\033[2m";
    private static final String RED = "\033[31m";
    private static final String GREEN = "\033[32m";
    private static final String YELLOW = "\033[33m";
    private static final String BLUE = "\033[34m";
    private static final String BG_RED = "\033[48;5;52m";
    private static final String BG_GREEN = "\033[48;5;22m";
    private static final String BG_YELLOW = "\033[48;5;94m";
    private static final String BG_BLUE = "\033[48;5;24m";

    private final Table left;
    private final Table right;
    private final List<Diff> diffs;
    private final int width;

    private int index;              // текущий diff
    private Diff.Kind filter;       // null = все

    public ConsoleViewer(Table left, Table right, List<Diff> diffs) {
        this.left = left;
        this.right = right;
        this.diffs = diffs;
        this.width = Math.min(110, Math.max(70, termWidth()));
    }

    private static int termWidth() {
        String c = System.getenv("COLUMNS");
        if (c != null) {
            try {
                return Integer.parseInt(c.trim());
            } catch (NumberFormatException ignored) {
                // fall through
            }
        }
        return 100;
    }

    public void run() throws IOException {
        if (diffs.isEmpty()) {
            System.out.println(GREEN + BOLD + "✔ Различий не найдено — таблицы идентичны." + RESET);
            return;
        }
        BufferedReader in = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        boolean running = true;
        while (running) {
            render();
            System.out.print(DIM + "n/p — след./пред. различие · g/G — первое/последнее ·"
                    + " f — фильтр типа (" + filterNames() + ") · q — выход > " + RESET);
            System.out.flush();
            String line = in.readLine();
            if (line == null) {
                break;
            }
            switch (line.strip().toLowerCase()) {
                case "n", "" -> move(1);
                case "p" -> move(-1);
                case "g" -> index = 0;
                case "G" -> index = visible().size() - 1;
                case "f" -> filter = nextFilter();
                case "q", "й", "exit" -> running = false;
                default -> { /* ignore */ }
            }
        }
    }

    private List<Integer> visible() {
        List<Integer> out = new java.util.ArrayList<>();
        for (int i = 0; i < diffs.size(); i++) {
            if (filter == null || diffs.get(i).kind() == filter) {
                out.add(i);
            }
        }
        return out;
    }

    private void move(int delta) {
        List<Integer> vis = visible();
        if (vis.isEmpty()) {
            return;
        }
        int pos = vis.indexOf(index);
        if (pos < 0) {
            pos = delta > 0 ? -1 : vis.size();
        }
        index = vis.get(clamp(pos + delta, 0, vis.size() - 1));
    }

    private Diff.Kind nextFilter() {
        Diff.Kind[] kinds = Diff.Kind.values();
        if (filter == null) {
            return Diff.Kind.CELL_CHANGED;
        }
        int next = filter.ordinal() + 1;
        return next >= kinds.length ? null : kinds[next];
    }

    private String filterNames() {
        return filter == null ? "все" : Diff.captionOf(filter);
    }

    private void render() {
        List<Integer> vis = visible();
        if (vis.isEmpty()) {
            System.out.println("\nНет различий типа «" + Diff.captionOf(filter) + "». 'f' — снять фильтр.");
            return;
        }
        if (!vis.contains(index)) {
            index = vis.get(0);
        }
        int pos = vis.indexOf(index) + 1;
        Diff d = diffs.get(index);

        System.out.print("\033[2J\033[H"); // clear screen
        System.out.printf("%s%sРазличие %d из %d (фильтр: %s)%s%n",
                BOLD, CYAN, pos, vis.size(), filterNames(), RESET);
        System.out.println(dim(left.fileName() + "  ↔  " + right.fileName()));
        System.out.println("=".repeat(width));

        switch (d.kind()) {
            case STRUCTURE -> {
                System.out.println(YELLOW + "! " + d.left() + RESET);
            }
            case CELL_CHANGED -> {
                System.out.println(BOLD + kindColor(d.kind())
                        + "≠ Строка " + d.row() + ", столбцы " + colRange(d) + RESET);
                System.out.println(dim("Заголовки: " + headersFor(d)));
                printPair(BG_YELLOW, YELLOW + "◀ левый файл: ", d.left());
                printPair(BG_BLUE, BLUE + "▶ правый файл: ", d.right());
                showContextRows(d);
            }
            case ROW_REMOVED -> {
                System.out.println(bold(RED) + "− Строка только в ЛЕВОМ файле (строка "
                        + d.row() + ")" + RESET);
                printFullRow(left, d.row(), BG_RED);
            }
            case ROW_ADDED -> {
                System.out.println(bold(GREEN) + "+ Строка только в ПРАВОМ файле (строка "
                        + d.row() + ")" + RESET);
                printFullRow(right, d.row(), BG_GREEN);
            }
        }
        System.out.println("=".repeat(width));
    }

    private static final String CYAN = "\033[36m";

    private void printPair(String bg, String label, String value) {
        int plain = visibleLen(label);
        System.out.println(label + RESET + bg + " " + cut(esc(value), Math.max(10, width - plain - 3))
                + " " + RESET);
    }

    /** Длина строки без ANSI-кодов. */
    private static int visibleLen(String s) {
        return s.replaceAll("\\u001b\\[[0-9;]*m", "").length();
    }

    private void showContextRows(Diff d) {
        int r = d.row() - 1;
        System.out.println(dim("Контекст (L | R), изменённые столбцы выделены:"));
        for (int rr = Math.max(0, r - 1); rr <= Math.min(Math.max(left.rowCount(), right.rowCount()) - 1, r + 1); rr++) {
            StringBuilder sb = new StringBuilder(rr == r ? BOLD + "→" : dim("  "));
            String[] lv = rr < left.rowCount() ? left.row(rr) : new String[left.columnCount()];
            String[] rv = rr < right.rowCount() ? right.row(rr) : new String[right.columnCount()];
            for (int c = 0; c < left.columnCount(); c++) {
                String l = c < lv.length && lv[c] != null ? lv[c] : "";
                String p = c < rv.length && rv[c] != null ? rv[c] : "";
                boolean changed = !l.equals(p);
                String cell = fit(Table.display(l), 12) + "│" + fit(Table.display(p), 12);
                sb.append(changed ? YELLOW + cell + RESET : dim(cell));
                sb.append(' ');
            }
            System.out.println(sb);
        }
    }

    private void printFullRow(Table t, int rowOneBased, String bg) {
        int r = rowOneBased - 1;
        if (r < 0 || r >= t.rowCount()) {
            return;
        }
        String[] vals = t.row(r);
        for (int c = 0; c < t.columnCount(); c++) {
            System.out.printf("  %-28s %s%n", dim(t.headers().get(c)),
                    bg + " " + esc(vals[c]) + " " + RESET);
        }
    }

    private String colRange(Diff d) {
        return d.colStart() == d.colEnd()
                ? String.valueOf(d.colStart() + 1)
                : (d.colStart() + 1) + "–" + (d.colEnd() + 1);
    }

    private String headersFor(Diff d) {
        StringBuilder sb = new StringBuilder();
        for (int c = d.colStart(); c <= Math.min(d.colEnd(), left.columnCount() - 1); c++) {
            if (!sb.isEmpty()) {
                sb.append(", ");
            }
            sb.append(left.headers().get(c));
        }
        return sb.toString();
    }

    private String kindColor(Diff.Kind k) {
        return switch (k) {
            case CELL_CHANGED -> YELLOW;
            case ROW_REMOVED -> RED;
            case ROW_ADDED -> GREEN;
            case STRUCTURE -> BLUE;
        };
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("\u0001", "·");
    }

    private static String cut(String s, int max) {
        return s.length() <= max ? s : s.substring(0, Math.max(1, max - 1)) + "…";
    }

    private static String fit(String s, int w) {
        String t = cut(s, w);
        return t + " ".repeat(Math.max(0, w - t.length()));
    }


    private static String bold(String s) {
        return BOLD + s;
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static String dim(Object s) {
        return DIM + s + RESET;
    }
}
