package dacn.data;

import dacn.data.DataStore.State;
import java.io.IOException;
import java.nio.file.*;

public final class Stores {
    private Stores() { }
    public static StateStore configured(Path directory) throws IOException {
        String mode = System.getProperty("dacn.storage", "mysql");
        if (mode.equals("file")) return new DataStore(directory);
        if (!mode.equals("mysql")) throw new IOException("dacn.storage chỉ nhận mysql hoặc file.");
        DatabaseConfig config = DatabaseConfig.load(Path.of(System.getProperty("dacn.db.config", "config/database.properties")));
        return mysql(config, directory);
    }

    public static StateStore mysql(DatabaseConfig config, Path directory) throws IOException {
        MySqlDataStore mysql = new MySqlDataStore(config, directory);
        return new StateStore() {
            @Override public State load() throws IOException {
                State state = mysql.load();
                if (state == null && config.importLegacy() && Files.isRegularFile(directory.resolve("minimart.dat"))) {
                    try (DataStore legacy = new DataStore(directory)) {
                        state = legacy.load();
                    }
                    if (state != null) mysql.save(state);
                }
                return state;
            }
            @Override public void save(State state) throws IOException { mysql.save(state); }
            @Override public Path directory() { return mysql.directory(); }
            @Override public String description() { return mysql.description(); }
            @Override public void close() throws IOException { mysql.close(); }
        };
    }
}
