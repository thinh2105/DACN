package dacn;

import dacn.data.DataStore;
import dacn.data.StateStore;
import dacn.service.StoreService;
import java.io.IOException;
import java.nio.file.Path;
import java.util.UUID;

/** Temporary credentials shared only by the fixtures in this test JVM. */
public final class TestAccounts {
    private static final String SECRET = UUID.randomUUID().toString();

    private TestAccounts() { }

    public static char[] password() { return SECRET.toCharArray(); }

    public static StoreService open(Path directory) throws IOException {
        return open(new DataStore(directory));
    }

    public static StoreService open(StateStore store) throws IOException {
        return new StoreService(store, username -> password());
    }
}
