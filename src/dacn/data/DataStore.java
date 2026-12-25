package dacn.data;

import dacn.model.Models.*;
import java.io.*;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.*;
import java.util.LinkedHashMap;
import java.util.Map;

/** Lưu snapshot giao dịch: chỉ công bố trạng thái mới sau khi ghi file thành công. */
public final class DataStore implements StateStore {
    public static final class State implements Serializable {
        private static final long serialVersionUID = 1L;
        public final int version = 1;
        public long sequence = 100;
        public final Map<String, Product> products = new LinkedHashMap<>();
        public final Map<String, Customer> customers = new LinkedHashMap<>();
        public final Map<String, Supplier> suppliers = new LinkedHashMap<>();
        public final Map<String, User> users = new LinkedHashMap<>();
        public final Map<String, Draft> drafts = new LinkedHashMap<>();
        public final Map<String, Invoice> invoices = new LinkedHashMap<>();
        public final Map<String, GoodsReceipt> receipts = new LinkedHashMap<>();
        public final Map<String, StockCheck> checks = new LinkedHashMap<>();
        public Map<String, Promotion> promotions = new LinkedHashMap<>();
        public Map<String, InventoryCycle> inventoryCycles = new LinkedHashMap<>();
        public Map<String, SalesShift> salesShifts = new LinkedHashMap<>();

        private void readObject(ObjectInputStream input) throws IOException, ClassNotFoundException {
            input.defaultReadObject();
            if (promotions == null) promotions = new LinkedHashMap<>();
            if (inventoryCycles == null) inventoryCycles = new LinkedHashMap<>();
            if (salesShifts == null) salesShifts = new LinkedHashMap<>();
        }

        public State copy() {
            State copy = new State();
            copy.sequence = sequence;
            copy.products.putAll(products);
            copy.customers.putAll(customers);
            copy.suppliers.putAll(suppliers);
            copy.users.putAll(users);
            copy.drafts.putAll(drafts);
            copy.invoices.putAll(invoices);
            copy.receipts.putAll(receipts);
            copy.checks.putAll(checks);
            copy.promotions.putAll(promotions);
            copy.inventoryCycles.putAll(inventoryCycles);
            copy.salesShifts.putAll(salesShifts);
            return copy;
        }
        public String nextId(String prefix) { return prefix + String.format("%06d", ++sequence); }
    }

    private final Path directory;
    private final Path file;
    private final FileChannel lockChannel;
    private final FileLock lock;

    public DataStore(Path directory) throws IOException {
        this.directory = directory.toAbsolutePath().normalize();
        Files.createDirectories(this.directory);
        file = this.directory.resolve("minimart.dat");
        lockChannel = FileChannel.open(this.directory.resolve("minimart.lock"),
                StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        FileLock acquired;
        try {
            acquired = lockChannel.tryLock();
        } catch (OverlappingFileLockException ex) {
            lockChannel.close();
            throw new IOException("Dữ liệu đang được mở bởi một cửa sổ ứng dụng khác.", ex);
        }
        if (acquired == null) {
            lockChannel.close();
            throw new IOException("Ứng dụng đang chạy. Hãy dùng cửa sổ đã mở.");
        }
        lock = acquired;
    }

    public Path directory() { return directory; }
    @Override public String description() { return "File dữ liệu cục bộ"; }

    public State load() throws IOException {
        if (!Files.exists(file)) return null;
        try (ObjectInputStream input = new ObjectInputStream(Files.newInputStream(file))) {
            input.setObjectInputFilter(ObjectInputFilter.Config.createFilter(
                    "maxdepth=40;maxrefs=500000;maxbytes=52428800;java.base/*;dacn.model.Models$*;dacn.data.DataStore$State;!*"));
            Object object = input.readObject();
            if (!(object instanceof State state) || state.version != 1) {
                throw new IOException("Định dạng dữ liệu không được hỗ trợ.");
            }
            return state;
        } catch (ClassNotFoundException | RuntimeException ex) {
            throw new IOException("Không đọc được dữ liệu. File gốc được giữ nguyên; kiểm tra bản .bak.", ex);
        }
    }

    public void save(State state) throws IOException {
        Path temporary = Files.createTempFile(directory, "minimart-", ".tmp");
        try {
            try (FileOutputStream stream = new FileOutputStream(temporary.toFile());
                    ObjectOutputStream output = new ObjectOutputStream(stream)) {
                output.writeObject(state);
                output.flush();
                stream.getFD().sync();
            }
            if (Files.exists(file)) {
                Files.copy(file, directory.resolve("minimart.dat.bak"), StandardCopyOption.REPLACE_EXISTING);
            }
            try {
                Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ex) {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    @Override public void close() throws IOException {
        try { if (lock.isValid()) lock.release(); }
        finally { lockChannel.close(); }
    }
}
