package ru.xlsxcompare.compare;

import ru.xlsxcompare.model.Diff;
import ru.xlsxcompare.model.Table;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Формирование отчётов о различиях: текстового и HTML. */
public final class Report {

    private Report() {
    }

    // ------------------------------------------------------------------ text

    public static String text(Table left, Table right, DiffEngine.Result result) {
        StringWriter sw = new StringWriter();
        PrintWriter p = new PrintWriter(sw);
        p.println("Сравнение файлов");
        p.println("  Левый  (эталон): " + left.fileName()
                + " [лист '" + left.sheetName() + "', "
                + left.columnCount() + " столбцов, " + left.rowCount() + " строк]");
        p.println("  Правый (сравн.): " + right.fileName()
                + " [лист '" + right.sheetName() + "', "
                + right.columnCount() + " столбцов, " + right.rowCount() + " строк]");
        p.println();

        if (result.diffs().isEmpty()) {
            p.println("РЕЗУЛЬТАТ: различий не найдено — таблицы идентичны.");
            p.flush();
            return sw.toString();
        }

        p.println("РЕЗУЛЬТАТ: найдено " + result.diffs().size() + " различий:");
        for (Diff.Kind k : Diff.Kind.values()) {
            long n = result.count(k);
            if (n > 0) {
                p.printf("  %s %-32s %d%n", k.symbol(), Diff.captionOf(k) + ":", n);
            }
        }
        for (String note : result.notes()) {
            p.println("  Примечание: " + note);
        }
        p.println();

        Map<Diff.Kind, List<Diff>> byKind = new LinkedHashMap<>();
        for (Diff d : result.diffs()) {
            byKind.computeIfAbsent(d.kind(), x -> new ArrayList<>()).add(d);
        }
        int shownTotal = 0;
        for (Map.Entry<Diff.Kind, List<Diff>> e : byKind.entrySet()) {
            p.println("=".repeat(78));
            p.println(Diff.captionOf(e.getKey()) + " (" + e.getValue().size() + ")");
            p.println("=".repeat(78));
            int shown = 0;
            for (Diff d : e.getValue()) {
                if (shown >= MAX_LINES_PER_KIND) {
                    p.println("  ... ещё " + (e.getValue().size() - shown)
                            + " (полный список — в HTML-отчёте)");
                    break;
                }
                p.print(renderTextDiff(d, left, right));
                shown++;
                shownTotal++;
            }
            p.println();
        }
        p.flush();
        return sw.toString();
    }

    private static final int MAX_LINES_PER_KIND = 100;

    private static String renderTextDiff(Diff d, Table left, Table right) {
        StringBuilder sb = new StringBuilder();
        switch (d.kind()) {
            case STRUCTURE -> sb.append("  ! ").append(d.left()).append('\n');
            case CELL_CHANGED -> {
                sb.append("  Строка ").append(d.row()).append(", столбц").append(d.colStart() == d.colEnd() ? "ы" : "");
                for (int c = d.colStart(); c <= d.colEnd(); c++) {
                    sb.append(c + 1).append(' ');
                }
                sb.append("(").append(headerNames(left, d)).append(")\n");
                sb.append("      L: ").append(d.left()).append('\n');
                sb.append("      R: ").append(d.right()).append('\n');
            }
            case ROW_REMOVED -> sb.append("  − Только в левом файле, строка ").append(d.row())
                    .append(": ").append(d.left()).append('\n');
            case ROW_ADDED -> sb.append("  + Только в правом файле, строка ").append(d.row())
                    .append(": ").append(d.right()).append('\n');
        }
        return sb.toString();
    }

    private static String headerNames(Table t, Diff d) {
        StringBuilder sb = new StringBuilder();
        for (int c = d.colStart(); c <= Math.min(d.colEnd(), t.columnCount() - 1); c++) {
            if (!sb.isEmpty()) {
                sb.append(", ");
            }
            sb.append(t.headers().get(c));
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------- html

    public static void writeHtml(Path out, Table left, Table right,
                                 DiffEngine.Result result) throws IOException {
        StringBuilder h = new StringBuilder(64 * 1024);
        h.append("""
                <!DOCTYPE html><html lang="ru"><head><meta charset="utf-8">
                <title>Сравнение </title><style>
                body{font:14px/1.45 "Segoe UI",Arial,sans-serif;margin:24px;color:#222}
                h1{font-size:22px} h2{font-size:17px;margin-top:28px;border-bottom:2px solid #ddd;padding-bottom:4px}
                table{border-collapse:collapse;width:100%;margin-top:8px}
                th,td{border:1px solid #bbb;padding:5px 8px;vertical-align:top;text-align:left}
                th{background:#f0f3f7;position:sticky;top:0}
                tr:nth-child(even) td{background:#fafbfc}
                .del{background:#ffd8d8!important;text-decoration:line-through;color:#8b0000}
                .add{background:#c9f2c9!important;color:#006400;font-weight:600}
                .chgL{background:#ffe9b3!important}.chgR{background:#d3ecff!important}
                .pos{white-space:nowrap;color:#555}
                .summary span{display:inline-block;margin-right:18px;padding:6px 12px;border-radius:6px;background:#eef1f5}
                .same{color:#0a7d0a;font-weight:600}
                caption{caption-side:top;text-align:left;font-weight:600;padding:4px 0}
                </style></head><body>
                """);
        h.append("<h1>Сравнение XLSX: ").append(es(left.fileName()))
                .append(" ↔ ").append(es(right.fileName())).append("</h1>");
        h.append("<p>Листы: «").append(es(left.sheetName())).append("» / «")
                .append(es(right.sheetName())).append("»; строк данных: ")
                .append(left.rowCount()).append(" / ").append(right.rowCount()).append("</p>");

        h.append("<div class=\"summary\">");
        if (result.diffs().isEmpty()) {
            h.append("<span class=\"same\">Различий не найдено — таблицы идентичны ✔</span>");
        } else {
            for (Diff.Kind k : Diff.Kind.values()) {
                long n = result.count(k);
                if (n > 0) {
                    h.append("<span>").append(k.symbol()).append(' ')
                            .append(es(Diff.captionOf(k))).append(": <b>").append(n)
                            .append("</b></span>");
                }
            }
        }
        h.append("</div>");
        for (String note : result.notes()) {
            h.append("<p><i>Примечание: ").append(es(note)).append("</i></p>");
        }

        Map<Diff.Kind, List<Diff>> byKind = new LinkedHashMap<>();
        for (Diff d : result.diffs()) {
            byKind.computeIfAbsent(d.kind(), x -> new ArrayList<>()).add(d);
        }

        for (Map.Entry<Diff.Kind, List<Diff>> e : byKind.entrySet()) {
            h.append("<h2>").append(es(Diff.captionOf(e.getKey())))
                    .append(" (").append(e.getValue().size()).append(")</h2>");
            switch (e.getKey()) {
                case STRUCTURE -> {
                    h.append("<table><tr><th>Описание</th></tr>");
                    for (Diff d : e.getValue()) {
                        h.append("<tr><td class=\"chgL\">").append(es(d.left())).append("</td></tr>");
                    }
                    h.append("</table>");
                }
                case CELL_CHANGED -> {
                    h.append("<table><tr><th>Строка</th><th>Столбец</th><th>Заголовок</th>")
                            .append("<th>L: ").append(es(left.fileName())).append("</th>")
                            .append("<th>R: ").append(es(right.fileName())).append("</th></tr>");
                    for (Diff d : e.getValue()) {
                        for (int c = d.colStart(); c <= d.colEnd(); c++) {
                            String hl = c < left.columnCount() ? left.headers().get(c) : "?";
                            String lv = cellVal(left, d.row() - 1, c);
                            String rv = cellVal(right, d.row() - 1, c);
                            boolean changed = !lv.equals(rv);
                            h.append("<tr><td class=\"pos\">").append(d.row()).append("</td>")
                                    .append("<td class=\"pos\">").append(c + 1).append("</td>")
                                    .append("<td>").append(es(hl)).append("</td>")
                                    .append(changed ? "<td class=\"chgL\">" : "<td>")
                                    .append(es(lv)).append("</td>")
                                    .append(changed ? "<td class=\"chgR\">" : "<td>")
                                    .append(es(rv)).append("</td></tr>");
                        }
                    }
                    h.append("</table>");
                }
                case ROW_REMOVED, ROW_ADDED -> {
                    boolean removed = e.getKey() == Diff.Kind.ROW_REMOVED;
                    Table t = removed ? left : right;
                    h.append("<table><tr><th>Строка</th>");
                    for (String hd : t.headers()) {
                        h.append("<th>").append(es(hd)).append("</th>");
                    }
                    h.append("</tr>");
                    for (Diff d : e.getValue()) {
                        String[] row = t.row(Math.max(0, d.row() - 1));
                        h.append("<tr><td class=\"pos\">").append(d.row()).append("</td>");
                        for (String v : row) {
                            h.append(removed ? "<td class=\"del\">" : "<td class=\"add\">")
                                    .append(es(v)).append("</td>");
                        }
                        h.append("</tr>");
                    }
                    h.append("</table>");
                }
            }
        }
        h.append("</body></html>");
        Files.writeString(out, h, StandardCharsets.UTF_8);
    }

    private static String cellVal(Table t, int rowIdx, int col) {
        if (rowIdx < 0 || rowIdx >= t.rowCount() || col >= t.columnCount()) {
            return "";
        }
        return Table.display(t.row(rowIdx)[col]);
    }

    private static String es(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("&", "&amp;").replace("<", "&lt;")
                .replace(">", "&gt;").replace("\"", "&quot;");
    }
}
