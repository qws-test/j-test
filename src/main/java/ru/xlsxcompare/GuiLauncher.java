package ru.xlsxcompare;

import ru.xlsxcompare.compare.DiffEngine;
import ru.xlsxcompare.compare.Report;
import ru.xlsxcompare.model.Diff;
import ru.xlsxcompare.model.Table;

import javax.swing.*;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableCellRenderer;
import java.awt.*;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Swing GUI: выбор двух файлов, ключевых колонок, запуск сравнения,
 * таблица различий с цветовой подсветкой и экспорт HTML-отчёта.
 */
final class GuiLauncher {

    private GuiLauncher() {
    }

    static void launch(Path defaultHtml) {
        if (GraphicsEnvironment.isHeadless()) {
            System.err.println("Графический режим недоступен (headless). Используйте CLI: "
                    + "java -cp \"libs/*:out\" ru.xlsxcompare.Main ФАЙЛ1 ФАЙЛ2");
            System.exit(2);
        }
        SwingUtilities.invokeLater(() -> new Frame(defaultHtml).showFrame());
    }

    // ------------------------------------------------------------------ frame

    private static final class Frame extends JFrame {

        private final Path htmlOut;
        private final List<JCheckBox> keyChecks = new ArrayList<>();
        private final DefaultTableModel model = new DefaultTableModel(
                new Object[]{"Тип", "Строка", "Столбцы", "Значение в левом файле",
                        "Значение в правом файле"}, 0) {
            @Override
            public boolean isCellEditable(int r, int c) {
                return false;
            }
        };
        private final JTable table = new JTable(model);
        private JLabel statusLabel = new JLabel(" ");

        Frame(Path htmlOut) {
            super("XLSX Compare — сравнение Excel-файлов");
            this.htmlOut = htmlOut;
            setDefaultCloseOperation(EXIT_ON_CLOSE);
            setSize(1150, 720);
            setLocationByPlatform(true);
            setLayout(new BorderLayout(6, 6));

            JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 6));
            JButton loadBtn = new JButton("Загрузить оба файла…");
            loadBtn.addActionListener(e -> loadFiles());
            JButton runBtn = new JButton("Сравнить ▶");
            runBtn.addActionListener(e -> runCompare());
            JButton htmlBtn = new JButton("Сохранить HTML-отчёт…");
            htmlBtn.addActionListener(e -> saveHtml());
            top.add(loadBtn);
            top.add(runBtn);
            top.add(htmlBtn);
            add(top, BorderLayout.NORTH);

            JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,
                    filePanel(), diffPanel());
            split.setDividerLocation(300);
            add(split, BorderLayout.CENTER);

            statusLabel.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
            add(statusLabel, BorderLayout.SOUTH);
        }

        void showFrame() {
            setVisible(true);
        }

        // --- левая панель ---------------------------------------------------
        private final FileChooser leftFc = new FileChooser("Левый (эталонный) файл");
        private final FileChooser rightFc = new FileChooser("Правый (сравниваемый) файл");

        private JPanel filePanel() {
            JPanel p = new JPanel(new BorderLayout(4, 4));
            p.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
            JPanel fields = new JPanel(new GridLayout(2, 1, 4, 8));
            fields.add(leftFc);
            fields.add(rightFc);
            p.add(fields, BorderLayout.NORTH);

            JPanel keys = new JPanel();
            keys.setLayout(new BoxLayout(keys, BoxLayout.Y_AXIS));
            keys.setBorder(BorderFactory.createTitledBorder("Ключевые колонки (для сопоставления строк)"));
            p.add(new JScrollPane(keys), BorderLayout.CENTER);
            p.putClientProperty("keysPanel", keys);
            return p;
        }

        private void refreshKeyChecks(Table t) {
            JPanel panel = findKeysPanel(getContentPane());
            if (panel == null) {
                return;
            }
            panel.removeAll();
            keyChecks.clear();
            for (int c = 0; c < t.columnCount(); c++) {
                JCheckBox cb = new JCheckBox((c + 1) + ". " + t.headers().get(c));
                cb.setSelected(c == 0);
                cb.setAlignmentX(Component.LEFT_ALIGNMENT);
                keyChecks.add(cb);
                panel.add(cb);
            }
            panel.revalidate();
            panel.repaint();
        }

        private static JPanel findKeysPanel(Container root) {
            if (root instanceof JPanel jp && jp.getClientProperty("keysPanel") != null) {
                return (JPanel) jp.getClientProperty("keysPanel");
            }
            for (Component ch : root.getComponents()) {
                if (ch instanceof Container cc) {
                    JPanel r = findKeysPanel(cc);
                    if (r != null) {
                        return r;
                    }
                }
            }
            return null;
        }

        // --- правая панель ----------------------------------------------------
        private JPanel diffPanel() {
            JPanel p = new JPanel(new BorderLayout());
            table.setRowHeight(22);
            table.setAutoResizeMode(JTable.AUTO_RESIZE_LAST_COLUMN);
            table.setDefaultRenderer(Object.class, new ColorRenderer());
            p.add(new JScrollPane(table), BorderLayout.CENTER);
            return p;
        }

        // --- действия ---------------------------------------------------------
        private void loadFiles() {
            JFileChooser fc = new JFileChooser();
            fc.setDialogTitle("Выберите первый (эталонный) XLSX");
            if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) {
                return;
            }
            leftFc.setFile(fc.getSelectedFile());
            fc.setDialogTitle("Выберите второй (сравниваемый) XLSX");
            if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
                rightFc.setFile(fc.getSelectedFile());
            }
            try {
                Table t = Table.load(leftFc.file());
                status("Файлы загружены. Колонки: " + t.columnCount()
                        + ", строк: " + t.rowCount() + ". Нажмите «Сравнить».");
                refreshKeyChecks(t);
            } catch (Exception ex) {
                err(ex);
            }
        }

        private void runCompare() {
            model.setRowCount(0);
            if (!leftFc.hasFile() || !rightFc.hasFile()) {
                JOptionPane.showMessageDialog(this,
                        "Сначала выберите оба файла через «Загрузить оба файлы…»",
                        "Нет файлов", JOptionPane.WARNING_MESSAGE);
                return;
            }
            try {
                Table left = Table.load(leftFc.file());
                Table right = Table.load(rightFc.file());
                boolean[] mask = new boolean[left.columnCount()];
                boolean any = false;
                for (int c = 0; c < mask.length && c < keyChecks.size(); c++) {
                    mask[c] = keyChecks.get(c).isSelected();
                    any |= mask[c];
                }
                if (!any) {
                    mask[0] = true;
                }
                DiffEngine.Result res = DiffEngine.compare(left, right, mask);
                for (Diff d : res.diffs()) {
                    model.addRow(new Object[]{
                            d.kind(),
                            d.row() > 0 ? d.row() : "",
                            d.kind() == Diff.Kind.CELL_CHANGED
                                    ? (d.colStart() + 1) + (d.colStart() == d.colEnd() ? "" : "–" + (d.colEnd() + 1))
                                    : "",
                            d.kind() == Diff.Kind.STRUCTURE ? d.left() : Table.display(d.left()),
                            Table.display(d.right())
                    });
                }
                Report.writeHtml(htmlOut, left, right, res);
                status(res.diffs().isEmpty()
                        ? "✔ Различий не найдено — таблицы идентичны."
                        : "Найдено различий: " + res.diffs().size()
                                + " (изменённых ячеек: " + res.count(Diff.Kind.CELL_CHANGED)
                                + ", удалённых строк: " + res.count(Diff.Kind.ROW_REMOVED)
                                + ", добавленных строк: " + res.count(Diff.Kind.ROW_ADDED) + ")"
                                + " · HTML: " + htmlOut.toAbsolutePath());
            } catch (Exception ex) {
                err(ex);
            }
        }

        private void saveHtml() {
            JFileChooser fc = new JFileChooser(htmlOut.toAbsolutePath().toString());
            fc.setDialogTitle("Сохранить HTML-отчёт");
            if (fc.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
                try {
                    Files.writeString(fc.getSelectedFile().toPath(),
                            Files.readString(htmlOut));
                    status("Отчёт сохранён: " + fc.getSelectedFile());
                } catch (Exception ex) {
                    err(ex);
                }
            }
        }

        private void status(String s) {
            statusLabel.setText(s);
        }

        private void err(Exception ex) {
            status("Ошибка: " + ex.getMessage());
            JOptionPane.showMessageDialog(this, ex.getMessage(), "Ошибка",
                    JOptionPane.ERROR_MESSAGE);
        }
    }

    // ------------------------------------------------------------- widgets

    /** Строка выбора файла. */
    private static final class FileChooser extends JPanel {
        private final JTextField field = new JTextField();
        private File file;

        FileChooser(String title) {
            setLayout(new BorderLayout(4, 0));
            setBorder(BorderFactory.createTitledBorder(title));
            field.setEditable(false);
            JButton btn = new JButton("Обзор…");
            btn.addActionListener(e -> {
                JFileChooser fc = new JFileChooser();
                if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
                    setFile(fc.getSelectedFile());
                }
            });
            add(field, BorderLayout.CENTER);
            add(btn, BorderLayout.EAST);
        }

        void setFile(File f) {
            file = f;
            field.setText(f.getName());
            field.setToolTipText(f.getAbsolutePath());
        }

        File file() {
            return file;
        }

        boolean hasFile() {
            return file != null && file.isFile();
        }
    }

    /** Рендерер: строки с изменёнными ячейками — жёлтым, удаления — красным, добавления — зелёным. */
    private static final class ColorRenderer extends DefaultTableCellRenderer {
        @Override
        public Component getTableCellRendererComponent(JTable t, Object v, boolean sel,
                                                        boolean focus, int row, int col) {
            Component c = super.getTableCellRendererComponent(t, v, sel, focus, row, col);
            if (!sel) {
                Object kind = t.getValueAt(row, 0);
                c.setBackground(bgFor((Diff.Kind) kind, col));
                c.setForeground(kind == Diff.Kind.STRUCTURE ? Color.BLUE : Color.BLACK);
            }
            setText(v == null ? "" : String.valueOf(v));
            return c;
        }

        private static Color bgFor(Diff.Kind k, int col) {
            return switch (k) {
                case CELL_CHANGED -> col == 3
                        ? new Color(0xFF, 0xE9, 0xB3)
                        : col == 4 ? new Color(0xD3, 0xEC, 0xFF) : Color.WHITE;
                case ROW_REMOVED -> new Color(0xFF, 0xD8, 0xD8);
                case ROW_ADDED -> new Color(0xC9, 0xF2, 0xC9);
                case STRUCTURE -> new Color(0xF0, 0xF0, 0xF0);
            };
        }
    }
}
