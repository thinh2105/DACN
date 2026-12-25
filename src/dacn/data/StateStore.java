package dacn.data;

import dacn.data.DataStore.State;
import java.io.IOException;
import java.nio.file.Path;

public interface StateStore extends AutoCloseable {
    State load() throws IOException;
    void save(State state) throws IOException;
    Path directory();
    String description();
    @Override void close() throws IOException;
}
