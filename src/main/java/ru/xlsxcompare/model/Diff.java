package ru.xlsxcompare.model;

/**
 * Одна найденная разница между двумя таблицами.
 *
 * @param kind     тип различия
 * @param row      номер строки данных (1 = первая строка после заголовка), либо -1
 * @param colStart индекс первой различающейся колонки (0-based)
 * @param colEnd   индекс последней различающейся колонки (включительно)
 * @param left     значение в левом файле (для STRUCTURE — описание)
 * @param right    значение в правом файле (для ROW_ADDED/REMOVED — ключ строки)
 */
public record Diff(Kind kind, int row, int colStart, int colEnd, String left, String right) {

    public enum Kind {
        /** Различающиеся ячейки на одной и той же позиции. */
        CELL_CHANGED("≠"),
        /** Строка есть только в левом (эталонном) файле. */
        ROW_REMOVED("−"),
        /** Строка есть только в правом файле. */
        ROW_ADDED("+"),
        /** Несовпадение структуры файлов. */
        STRUCTURE("!");

        private final String symbol;

        Kind(String symbol) {
            this.symbol = symbol;
        }

        public String symbol() {
            return symbol;
        }
    }

    public static String captionOf(Kind k) {
        return switch (k) {
            case CELL_CHANGED -> "Изменённые ячейки";
            case ROW_REMOVED -> "Строки только в левом файле";
            case ROW_ADDED -> "Строки только в правом файле";
            case STRUCTURE -> "Отличия структуры";
        };
    }

    /** Человекочитаемое описание позиции различия. */
    public String position() {
        return switch (kind) {
            case CELL_CHANGED -> "строка " + row + ", столбцы " + colList();
            case ROW_REMOVED, ROW_ADDED -> "строка " + row;
            case STRUCTURE -> left;
        };
    }

    private String colList() {
        StringBuilder sb = new StringBuilder();
        for (int c = colStart; c <= colEnd; c++) {
            if (!sb.isEmpty()) {
                sb.append(", ");
            }
            sb.append(c + 1);
        }
        return sb.toString();
    }
}
