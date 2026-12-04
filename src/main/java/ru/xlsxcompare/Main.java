package ru.xlsxcompare;

import ru.xlsxcompare.compare.DiffEngine;
import ru.xlsxcompare.compare.Report;
import ru.xlsxcompare.model.Diff;
import ru.xlsxcompare.model.Table;
import ru.xlsxcompare.ui.ConsoleViewer;

import java.awt.Desktop;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Точка входа: сравнение двух XLSX-файлов одинаковой структуры.
 *
 * Запуск GUI:      java -cp "libs/*:out" ru.xlsxcompare.Main
 * Запуск CLI:      java -cp "libs/*:out" ru.xlsxcompare.Main file1.xlsx file2.xlsx [ключ:ИмяКолонки] [--html out.html] [--no-gui]
 */
public final class Main {

    public static void main(String[] args) throws Exception {
        System.setProperty("java.awt.headless", "false");
        List<String> positional = new ArrayList<>();
        List<String> keyCols = new ArrayList<>();
        String htmlArg = null;
        boolean noGui = false;

        for (int i = 0; i < args.length; i++) {
            String a = args[i];
            switch (a) {
                case "--help", "-h" -> {
                    usage();
                    return;
                }
                case "--no-gui" -> noGui = true;
                case "--key" -> {
                    if (++i >= args.length) {
                        die("После --key нужен список колонок через запятую");
                    }
                    keyCols.addAll(List.of(args[i].split(",")));
                }
                case "--html" -> {
                    if (++i >= args.length) {
                        die("После --html нужен путь к файлу отчёта");
                    }
                    htmlArg = args[i];
                }
                default -> {
                    if (a.startsWith("--")) {
                        die("Неизвестный параметр: " + a);
                    }
                    positional.add(a);
                }
            }
        }

        Path htmlOut = htmlArg == null
                ? Files.createTempFile("xlsx-diff-", ".html")
                : Path.of(htmlArg);

        if (positional.size() >= 2) {
            runCli(Path.of(positional.get(0)), Path.of(positional.get(1)), keyCols, htmlOut, !noGui);
        } else if (positional.isEmpty() && !noGui) {
            GuiLauncher.launch(htmlOut);
        } else {
            usage();
            System.exit(2);
        }
    }

    /** Пакетный режим. Возвращает число найденных различий. */
    public static int runCli(Path f1, Path f2, List<String> keyColNames,
                             Path htmlOut, boolean openHtml) throws Exception {
        Table left = load(f1);
        Table right = load(f2);
        boolean[] keyCols = resolveKeyColumns(left, keyColNames);

        DiffEngine.Result result = DiffEngine.compare(left, right, keyCols);
        System.out.print(Report.text(left, right, result));

        Report.writeHtml(htmlOut, left, right, result);
        System.out.println("HTML-отчёт: " + htmlOut.toAbsolutePath());
        if (openHtml) {
            openInBrowser(htmlOut);
        }

        // Интерактивный просмотр только для настоящей консоли
        if (System.console() != null && !result.diffs().isEmpty()) {
            new ConsoleViewer(left, right, result.diffs()).run();
        }
        return result.diffs().size();
    }

    private static Table load(Path p) {
        File f = p.toFile();
        if (!f.isFile()) {
            die("Файл не найден: " + p.toAbsolutePath());
        }
        if (!p.toString().toLowerCase().endsWith(".xlsx")) {
            die("Ожидается формат .xlsx: " + p);
        }
        try {
            return Table.load(f);
        } catch (Exception e) {
            die("Не удалось прочитать «" + f.getName() + "»: " + e.getMessage());
            throw new IllegalStateException(e); // недостижимо
        }
    }

    /** Имена/номера ключевых колонок → битовая маска; пусто = первая колонка. */
    static boolean[] resolveKeyColumns(Table t, List<String> names) {
        boolean[] mask = new boolean[t.columnCount()];
        if (names == null || names.isEmpty()) {
            mask[0] = true; // разумное значение по умолчанию
            return mask;
        }
        for (String n : names) {
            String s = n.trim();
            if (s.isEmpty()) {
                continue;
            }
            boolean matched = false;
            for (int c = 0; c < t.columnCount(); c++) {
                if (t.headers().get(c).equalsIgnoreCase(s) || String.valueOf(c + 1).equals(s)) {
                    mask[c] = true;
                    matched = true;
                }
            }
            if (!matched) {
                die("Ключевая колонка не найдена: «" + s + "». Доступны: "
                        + String.join(", ", t.headers()));
            }
        }
        return mask;
    }

    private static void openInBrowser(Path html) {
        try {
            if (Desktop.isDesktopSupported()
                    && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(html.toUri());
            }
        } catch (Throwable ignored) {
            // в headless-среде просто печатаем путь
        }
    }

    private static void usage() {
        System.out.println("""
                XLSX Compare — сравнение двух Excel-файлов (.xlsx) одинаковой структуры.

                Использование:
                  GUI:  java -cp "libs/*:out" ru.xlsxcompare.Main
                  CLI:  java -cp "libs/*:out" ru.xlsxcompare.Main ФАЙЛ1 ФАЙЛ2 [параметры]

                Параметры CLI:
                  --key "Колонка[,КолонкаN]"  колонки-ключи для сопоставления строк
                                              (по имени заголовка или номеру; по умолчанию — первая)
                  --html ФАЙЛ                 сохранить HTML-отчёт (по умолчанию — временный файл)
                  --no-gui                    не открывать браузер/интерактивный просмотр

                Результат: вывод различий (изменённые ячейки, удалённые/добавленные строки,
                отличия структуры) + раскрашенный HTML-отчёт. Код возврата: число различий
                (0 — файлы идентичны).""");
    }

    private static void die(String msg) {
        System.err.println("Ошибка: " + msg);
        System.exit(2);
    }

    /** Утилита для тестов: список diff'ов из CLI-сравнения. */
    public static List<Diff> compareForTest(Path f1, Path f2, List<String> keys) throws Exception {
        Table left = Table.load(f1.toFile());
        Table right = Table.load(f2.toFile());
        return DiffEngine.compare(left, right, resolveKeyColumns(left, keys)).diffs();
    }
}
