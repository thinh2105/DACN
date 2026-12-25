package dacn.ui;

import java.awt.Component;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import javax.swing.JFileChooser;
import javax.swing.filechooser.FileNameExtensionFilter;

final class InventoryCsv {
    private InventoryCsv() { }

    static Path save(Component owner, String filename, String contents) throws IOException {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Xuất chi tiết kiểm kê");
        chooser.setFileFilter(new FileNameExtensionFilter("Tệp CSV (*.csv)", "csv"));
        chooser.setSelectedFile(new java.io.File(filename));
        if (chooser.showSaveDialog(owner) != JFileChooser.APPROVE_OPTION) return null;
        Path path = chooser.getSelectedFile().toPath();
        String name = path.getFileName().toString();
        if (!name.toLowerCase(Locale.ROOT).endsWith(".csv")) path = path.resolveSibling(name + ".csv");
        if (Files.exists(path) && !Ui.confirm(owner, "File đã tồn tại. Ghi đè?")) return null;
        Files.writeString(path, contents, StandardCharsets.UTF_8);
        return path.toAbsolutePath();
    }

    static String cell(String value) {
        String text = value == null ? "" : value;
        String normalized = text.stripLeading();
        if ((!normalized.isEmpty() && "=+-@".indexOf(normalized.charAt(0)) >= 0)
                || text.startsWith("\t") || text.startsWith("\r")) text = "'" + text;
        return "\"" + text.replace("\"", "\"\"") + "\"";
    }
}
