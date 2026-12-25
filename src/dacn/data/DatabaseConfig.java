package dacn.data;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.*;
import java.util.Properties;

/** Thông tin đăng nhập ở file ngoài source/JAR hoặc biến môi trường. */
public final class DatabaseConfig {
    private final Properties values;
    private final Path path;

    private DatabaseConfig(Path path, Properties values) throws IOException {
        this.path = path.toAbsolutePath().normalize();
        this.values = new Properties();
        this.values.putAll(values);
        if (!database().matches("[A-Za-z0-9_]{1,64}")) throw new IOException("db.name chỉ gồm chữ, số và dấu gạch dưới.");
        if (!host().matches("[A-Za-z0-9.:-]+")) throw new IOException("db.host không hợp lệ.");
        try {
            int port = Integer.parseInt(value("port", "3306"));
            if (port < 1 || port > 65535) throw new NumberFormatException();
        } catch (NumberFormatException ex) { throw new IOException("db.port phải từ 1 đến 65535."); }
    }

    public static DatabaseConfig load(Path path) throws IOException {
        if (!Files.isRegularFile(path)) {
            throw new IOException("Thiếu " + path + ". Sao chép config/database.example.properties và điền tài khoản MySQL.");
        }
        Properties values = new Properties();
        try (Reader reader = Files.newBufferedReader(path, StandardCharsets.UTF_8)) { values.load(reader); }
        return new DatabaseConfig(path, values);
    }

    public static DatabaseConfig of(Path path, Properties values) throws IOException {
        return new DatabaseConfig(path, values);
    }

    private String value(String name, String fallback) {
        String environment = System.getenv("MINIMART_DB_" + name.toUpperCase(java.util.Locale.ROOT));
        return environment != null ? environment : values.getProperty("db." + name, fallback);
    }
    public String database() { return value("name", "minimart_demo").strip(); }
    public String host() { return value("host", "127.0.0.1").strip(); }
    public String user() { return value("user", "minimart_app").strip(); }
    public boolean importLegacy() { return Boolean.parseBoolean(value("importLegacy", "false")); }
    public String label() { return "MySQL · " + host() + ":" + value("port", "3306") + "/" + database(); }
    public Path path() { return path; }
    public DatabaseConfig forDatabase(String name) throws IOException {
        Properties copy = new Properties();
        for (String key : new String[]{"host", "port", "user", "password", "sslMode",
                "allowPublicKeyRetrieval", "createDatabase", "importLegacy"}) {
            String fallback = values.getProperty("db." + key);
            String resolved = value(key, fallback);
            if (resolved != null) copy.setProperty("db." + key, resolved);
        }
        copy.setProperty("db.name", name);
        return new DatabaseConfig(path, copy);
    }

    private String url(boolean withDatabase) {
        String hostname = host().contains(":") ? "[" + host() + "]" : host();
        return "jdbc:mysql://" + hostname + ":" + value("port", "3306") + "/" + (withDatabase ? database() : "");
    }
    public Connection connect() throws IOException {
        try { Class.forName("com.mysql.cj.jdbc.Driver"); }
        catch (ClassNotFoundException ex) {
            throw new IOException("Thiếu MySQL Connector/J. Chạy build.bat để đóng gói thư viện vào dist/lib.", ex);
        }
        Properties jdbc = new Properties();
        jdbc.setProperty("user", user());
        jdbc.setProperty("password", value("password", ""));
        jdbc.setProperty("characterEncoding", "UTF-8");
        jdbc.setProperty("connectionTimeZone", "+07:00");
        jdbc.setProperty("sslMode", value("sslMode", "PREFERRED"));
        jdbc.setProperty("allowPublicKeyRetrieval", value("allowPublicKeyRetrieval", "false"));
        jdbc.setProperty("connectTimeout", "5000");
        jdbc.setProperty("socketTimeout", "15000");
        jdbc.setProperty("tcpKeepAlive", "true");
        try {
            try { return DriverManager.getConnection(url(true), jdbc); }
            catch (SQLException ex) {
                if (ex.getErrorCode() != 1049 || !Boolean.parseBoolean(value("createDatabase", "true"))) throw ex;
            }
            try (Connection server = DriverManager.getConnection(url(false), jdbc);
                    Statement statement = server.createStatement()) {
                statement.executeUpdate("CREATE DATABASE IF NOT EXISTS `" + database()
                        + "` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
            }
            return DriverManager.getConnection(url(true), jdbc);
        } catch (SQLException ex) {
            String hint = ex.getErrorCode() == 1045 ? "Sai tài khoản hoặc mật khẩu MySQL."
                    : ex.getErrorCode() == 1044 ? "Tài khoản MySQL chưa có quyền tạo/mở database."
                    : "Kiểm tra dịch vụ MySQL, địa chỉ, cổng và quyền truy cập.";
            throw new IOException("Không kết nối được " + label() + ". " + hint
                    + "\nCấu hình: " + path + " (SQLState: " + ex.getSQLState() + ", mã " + ex.getErrorCode() + ").", ex);
        } finally { jdbc.remove("password"); }
    }
}
