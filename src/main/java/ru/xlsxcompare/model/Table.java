package ru.xlsxcompare.model;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * Загруженная таблица: заголовки + строки данных (текстовое представление ячеек).
 */
public final class Table {

    private static final DateTimeFormatter DT_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter D_FMT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private final String fileName;
    private final String sheetName;
    private final List<String> headers;
    /** Нормализованные текстовые значения ячеек, [строка][колонка]. */
    private final List<String[]> rows;

    private Table(String fileName, String sheetName, List<String> headers, List<String[]> rows) {
        this.fileName = fileName;
        this.sheetName = sheetName;
        this.headers = headers;
        this.rows = rows;
    }

    public static Table load(File file) throws IOException {
        try (InputStream in = new java.io.FileInputStream(file);
             XSSFWorkbook wb = new XSSFWorkbook(in)) {
            if (wb.getNumberOfSheets() == 0) {
                throw new IOException("В файле " + file.getName() + " нет ни одного листа");
            }
            Sheet sheet = wb.getSheetAt(0);
            int lastRow = sheet.getLastRowNum();
            int cols = 0;
            for (int r = 0; r <= Math.min(lastRow, 50); r++) {
                Row row = sheet.getRow(r);
                if (row != null) {
                    cols = Math.max(cols, row.getLastCellNum());
                }
            }
            if (cols <= 0) {
                throw new IOException("Лист '" + sheet.getSheetName() + "' в файле "
                        + file.getName() + " пуст");
            }

            List<String> headers = new ArrayList<>(cols);
            Row headerRow = sheet.getRow(0);
            for (int c = 0; c < cols; c++) {
                String h = headerRow == null ? "" : cellText(headerRow.getCell(c));
                headers.add(h.isBlank() ? "(столбец " + (c + 1) + ")" : h.trim());
            }

            List<String[]> rows = new ArrayList<>();
            for (int r = 1; r <= lastRow; r++) {
                Row row = sheet.getRow(r);
                String[] vals = new String[cols];
                boolean empty = true;
                for (int c = 0; c < cols; c++) {
                    vals[c] = row == null ? "" : cellText(row.getCell(c));
                    if (!vals[c].isEmpty()) {
                        empty = false;
                    }
                }
                if (empty) {
                    continue; // полностью пустые строки игнорируются в обоих файлах
                }
                rows.add(vals);
            }
            return new Table(file.getName(), sheet.getSheetName(), headers, rows);
        }
    }

    /**
     * Универсальное текстовое представление ячейки: числа нормализуются
     * (1,50 == 1.5 == "1.5"), даты — к ISO, булевы/формулы — к стабильному виду.
     */
    private static String cellText(Cell cell) {
        if (cell == null) {
            return "";
        }
        CellType type = cell.getCellType() == CellType.FORMULA
                ? cell.getCachedFormulaResultType()
                : cell.getCellType();
        return switch (type) {
            case STRING -> normalizeSpace(cell.getStringCellValue());
            case BOOLEAN -> Boolean.toString(cell.getBooleanCellValue());
            case NUMERIC -> numericText(cell);
            case FORMULA -> normalizeSpace(cell.getCellFormula());
            default -> "";
        };
    }

    private static String numericText(Cell cell) {
        double d = cell.getNumericCellValue();
        if (DateUtil.isCellDateFormatted(cell)) {
            var dt = cell.getLocalDateTimeCellValue();
            return (dt.getHour() == 0 && dt.getMinute() == 0 && dt.getSecond() == 0)
                    ? dt.format(D_FMT)
                    : dt.format(DT_FMT);
        }
        if (Double.isNaN(d) || Double.isInfinite(d)) {
            return Double.toString(d);
        }
        BigDecimal bd = BigDecimal.valueOf(d).stripTrailingZeros();
        if (bd.scale() < 0) {
            bd = bd.setScale(0);
        }
        return bd.toPlainString().replace(',', '.');
    }

    private static String normalizeSpace(String s) {
        return s == null ? "" : s.strip().replaceAll("\\s+", " ");
    }

    public String fileName() {
        return fileName;
    }

    public String sheetName() {
        return sheetName;
    }

    public List<String> headers() {
        return headers;
    }

    public int columnCount() {
        return headers.size();
    }

    public int rowCount() {
        return rows.size();
    }

    public String[] row(int i) {
        return rows.get(i);
    }

    /** Ключ строки по выбранным «ключевым» колонкам (если не выбраны — все колонки). */
    public String key(int i, boolean[] keyCols) {
        StringBuilder sb = new StringBuilder();
        for (int c = 0; c < headers.size(); c++) {
            if (keyCols.length == 0 || (c < keyCols.length && keyCols[c])) {
                if (!sb.isEmpty()) {
                    sb.append('\u0001');
                }
                sb.append(rows.get(i)[c]);
            }
        }
        return sb.toString();
    }

    /** Подпись всей строки (для поиска перемещений и дубликатов). */
    public String signature(int i) {
        return String.join("\u0001", rows.get(i));
    }

    /** Значение для отображения: пустая ячейка показывается как «∅». */
    public static String display(String v) {
        return v == null || v.isEmpty() ? "∅" : v;
    }
}
